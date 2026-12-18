const checks = new Map<string, Promise<boolean>>()

export function hasPortraitColor(src: string): Promise<boolean> {
  const cached = checks.get(src)
  if (cached) return cached

  const result = new Promise<boolean>(resolve => {
    const image = new Image()
    image.onerror = () => {
      checks.delete(src)
      resolve(false)
    }
    image.onload = () => {
      try {
        const canvas = document.createElement('canvas')
        canvas.width = canvas.height = 64
        const context = canvas.getContext('2d')
        if (!context) return resolve(false)
        context.drawImage(image, 0, 0, 64, 64)
        const { data } = context.getImageData(0, 0, 64, 64)
        let visible = 0
        let colored = 0
        for (let index = 0; index < data.length; index += 4) {
          const r = data[index], g = data[index + 1], b = data[index + 2]
          const brightest = Math.max(r, g, b)
          if (data[index + 3] < 192 || brightest <= 26) continue
          visible++
          if (brightest - Math.min(r, g, b) >= 16) colored++
        }
        resolve(visible > 0 && colored / visible >= 0.08)
      } catch {
        resolve(false)
      }
    }
    image.src = src
  })
  checks.set(src, result)
  return result
}
