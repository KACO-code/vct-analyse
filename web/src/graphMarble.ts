import {
  CanvasTexture, Color, Group, Mesh, ShaderMaterial, SphereGeometry, Sprite, SpriteMaterial, SRGBColorSpace,
} from 'three'
import { graphRegionColors, nodeTypes, type GraphNode } from './graph'
import { findMedia, loadMediaIndex, type MediaAsset, type MediaGroup } from './media'

function loadImage(src: string) {
  return new Promise<HTMLImageElement>((resolve, reject) => {
    const image = new Image()
    image.onload = () => resolve(image)
    image.onerror = reject
    image.src = src
  })
}

const vertexShader = /* glsl */ `
  varying vec3 surfaceNormal;
  varying vec3 viewDirection;

  void main() {
    vec4 positionInView = modelViewMatrix * vec4(position, 1.0);
    surfaceNormal = normalMatrix * normal;
    viewDirection = -positionInView.xyz;
    gl_Position = projectionMatrix * positionInView;
  }
`

const fragmentShader = /* glsl */ `
  uniform vec3 tint;
  uniform float pictured;
  uniform float selected;
  varying vec3 surfaceNormal;
  varying vec3 viewDirection;

  void main() {
    vec3 normal = normalize(surfaceNormal);
    vec3 eye = normalize(viewDirection);
    float facing = clamp(dot(normal, eye), 0.0, 1.0);
    float rim = pow(1.0 - facing, 2.5);
    float light = clamp(dot(normal, normalize(vec3(-0.65, 0.75, 0.85))), 0.0, 1.0);
    float glint = pow(light, 26.0);
    float bounce = pow(max(dot(normal, normalize(vec3(0.5, -0.85, 0.22))), 0.0), 13.0);
    vec3 ice = vec3(0.7, 0.84, 1.0);
    vec3 body = tint * (0.16 + 0.75 * light);
    vec3 surface = mix(body, ice, pictured * 0.22 + rim * 0.36);
    surface = mix(surface, vec3(0.96, 0.99, 1.0), clamp(glint * 0.98 + bounce * 0.35 + selected * rim * 0.95, 0.0, 1.0));
    float opacity = mix(0.9 - rim * 0.32, 0.055 + rim * 0.55, pictured);
    opacity = clamp(max(opacity, glint * 0.94) + bounce * 0.22 + selected * rim * 0.45, 0.0, 1.0);

    gl_FragColor = vec4(surface, opacity);
    #include <colorspace_fragment>
  }
`

function mediaGroup(type: GraphNode['type']): MediaGroup | undefined {
  switch (type) {
    case 'team': return 'teams'
    case 'player': return 'players'
    case 'event': return 'events'
    case 'map': return 'maps'
  }
}

function imageTexture(image: HTMLImageElement, asset: MediaAsset, group: MediaGroup) {
  const canvas = document.createElement('canvas')
  const size = 192
  canvas.width = canvas.height = size
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  const center = size / 2

  ctx.beginPath()
  ctx.arc(center, center, center - 1, 0, Math.PI * 2)
  ctx.clip()
  ctx.fillStyle = asset.lightBackground ? '#e9eff7' : '#223347'
  ctx.fillRect(0, 0, size, size)
  const scale = group === 'players' || group === 'maps'
    ? Math.max(size / image.naturalWidth, size / image.naturalHeight)
    : Math.min(size / image.naturalWidth, size / image.naturalHeight) * 0.72
  const width = image.naturalWidth * scale
  const height = image.naturalHeight * scale
  ctx.drawImage(image, (size - width) / 2, (size - height) * (group === 'players' ? 0.32 : 0.5), width, height)

  const texture = new CanvasTexture(canvas)
  texture.colorSpace = SRGBColorSpace
  return texture
}

function seasonLabel(year: string, radius: number) {
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = 192
  const ctx = canvas.getContext('2d')
  if (!ctx) return

  ctx.font = '700 68px "Instrument Sans", "Segoe UI", sans-serif'
  ctx.fillStyle = '#15263a'
  ctx.textAlign = 'center'
  ctx.textBaseline = 'middle'
  ctx.fillText(year, 96, 96, 156)

  const texture = new CanvasTexture(canvas)
  texture.colorSpace = SRGBColorSpace
  const label = new Sprite(new SpriteMaterial({ map: texture, transparent: true, depthWrite: false, toneMapped: false }))
  label.scale.setScalar(radius * 1.65)
  label.raycast = () => {}
  return label
}

export function createGraphMarble(node: GraphNode, selected: boolean) {
  const group = mediaGroup(node.type)
  const type = nodeTypes[node.type]
  const color = node.type === 'region' && node.region ? graphRegionColors[node.region] : type.color
  const radius = Math.cbrt(type.size) * (group ? 4.9 : 4)
  const material = new ShaderMaterial({
    uniforms: {
      tint: { value: new Color(color) },
      pictured: { value: 0 },
      selected: { value: Number(selected) },
    },
    vertexShader,
    fragmentShader,
    transparent: true,
    depthWrite: false,
    toneMapped: false,
  })
  const shell = new Mesh(new SphereGeometry(radius, 24, 16), material)
  shell.renderOrder = 1
  const object = new Group()
  object.add(shell)

  if (node.type === 'season') {
    const label = seasonLabel(String(node.season ?? node.id), radius)
    if (label) {
      // Draw the year over its shell in the same depth-sorted pass.
      label.renderOrder = shell.renderOrder
      object.add(label)
    }
  }

  return {
    object,
    select(value: boolean) {
      material.uniforms.selected.value = Number(value)
    },
    async loadPicture(isCurrent: () => boolean) {
      if (!group) return
      const key = group === 'maps' ? node.name : node.id
      const asset = findMedia(group, key, await loadMediaIndex(group))
      if (!asset || !isCurrent()) return
      try {
        const image = await loadImage(asset.src)
        if (!isCurrent()) return
        const texture = imageTexture(image, asset, group)
        if (!texture) return
        const badge = new Sprite(new SpriteMaterial({ map: texture, alphaTest: 0.35, toneMapped: false }))
        badge.scale.setScalar(radius * 1.53)
        // The sphere already provides a wider click target.
        badge.raycast = () => {}
        object.add(badge)
        material.uniforms.pictured.value = 1
      } catch {
        // An unavailable or undecodable image keeps the colored marble.
      }
    },
  }
}
