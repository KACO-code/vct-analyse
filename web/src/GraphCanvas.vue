<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref, watch } from 'vue'
import ForceGraph3D, { type ConfigOptions, type ForceGraph3DInstance } from '3d-force-graph'
import type { OrbitControls } from 'three/addons/controls/OrbitControls.js'
import { nodeKey, type GraphNode, type SceneLink } from './graph'
import { createGraphMarble } from './graphMarble'
import { mapLabel, regions } from './labels'

type SceneNode = GraphNode & { sceneId: string; x?: number; y?: number; z?: number }
const SceneGraph = ForceGraph3D as unknown as new (element: HTMLElement, options: ConfigOptions) => ForceGraph3DInstance<SceneNode>
const props = defineProps<{ nodes: GraphNode[]; links: SceneLink[]; selected: string; autoRotate: boolean; rotationMultiplier: number }>()
const emit = defineEmits<{ select: [node: GraphNode]; unavailable: [] }>()
const host = ref<HTMLDivElement>()
let graph: ForceGraph3DInstance<SceneNode> | undefined
let orbitControls: OrbitControls | undefined
let observer: ResizeObserver | undefined
const marbles = new Map<SceneNode, ReturnType<typeof createGraphMarble>>()
const baseRotationSpeed = 0.9

function updateRotation() {
  if (!orbitControls) return
  orbitControls.autoRotateSpeed = baseRotationSpeed * props.rotationMultiplier
  orbitControls.autoRotate = props.autoRotate
}

function resize() {
  if (!host.value || !graph) return
  graph.width(host.value.clientWidth).height(host.value.clientHeight)
}
function draw() {
  if (!graph) return
  const previous = new Map(graph.graphData().nodes.map(node => [nodeKey(node), node]))
  const nodes = props.nodes.map(node => Object.assign(previous.get(nodeKey(node)) ?? { sceneId: nodeKey(node) }, node))
  const retained = new Set(nodes)
  for (const node of marbles.keys()) {
    if (!retained.has(node)) marbles.delete(node)
  }
  graph.graphData({ nodes, links: props.links.map(link => ({ ...link })) })
}
function center() {
  const node = graph?.graphData().nodes.find(item => nodeKey(item) === props.selected)
  if (!node || node.x == null || node.y == null || node.z == null) return
  graph?.cameraPosition({ x: node.x + 52, y: node.y + 26, z: node.z + 96 },
    { x: node.x, y: node.y, z: node.z }, 420)
}
function fit() { graph?.zoomToFit(420, 44) }
defineExpose({ fit, center })

function nodeObject(node: SceneNode) {
  const marble = createGraphMarble(node, node.sceneId === props.selected)
  marbles.set(node, marble)
  void marble.loadPicture(() => marbles.get(node) === marble)
  return marble.object
}

onMounted(() => {
  if (!host.value) return
  try {
    const surface = host.value
    graph = new SceneGraph(surface, { controlType: 'orbit', rendererConfig: { antialias: true } })
    orbitControls = graph.controls() as OrbitControls
    updateRotation()
    graph
      .backgroundColor('#111e2e')
      .nodeId('sceneId')
      .nodeThreeObject(nodeObject)
      .nodeLabel(node => {
        const label = document.createElement('span')
        label.textContent = node.type === 'map' ? mapLabel(node.name)
          : node.type === 'region' && node.region ? regions[node.region].name : node.name
        return label.outerHTML
      })
      .linkColor('#7899bb')
      .linkOpacity(.45)
      .cooldownTicks(100)
      .showNavInfo(false)
      .onNodeClick(node => emit('select', node))
    graph.cameraPosition({ x: 0, y: 0, z: 260 }, { x: 0, y: 0, z: 0 })
    resize()
    observer = new ResizeObserver(resize)
    observer.observe(surface)
    draw()
  } catch {
    emit('unavailable')
  }
})
watch(() => [props.nodes, props.links], draw)
watch([() => props.autoRotate, () => props.rotationMultiplier], updateRotation)
watch(() => props.selected, selected => {
  for (const [node, marble] of marbles) marble.select(node.sceneId === selected)
})
onBeforeUnmount(() => {
  marbles.clear()
  observer?.disconnect()
  if (graph) {
    const renderer = graph.renderer()
    graph._destructor()
    renderer.dispose()
    renderer.forceContextLoss()
  }
})
</script>

<template>
  <div ref="host" class="graph-canvas" aria-label="3D 关系网络"></div>
</template>
