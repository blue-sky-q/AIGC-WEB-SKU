const clamp = (v, min, max) => Math.min(max, Math.max(min, v))
const dist = (a, b) => Math.hypot(a.x - b.x, a.y - b.y)
const angle = (a, b) => Math.atan2(b.y - a.y, b.x - a.x)
const middle = (a, b) => ({ x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 })
function fit(w, h, cw, ch) {
  const k = Math.min(cw / w, ch / h)
  return { w, h, k, dx: (cw - w * k) / 2, dy: (ch - h * k) / 2 }
}
// CanvasTouch.x/y are local CSS pixels. Device pixel ratio applies only when painting.
function point(t, v) {
  return { x: clamp((t.x - v.dx) / v.k, 0, v.w), y: clamp((t.y - v.dy) / v.k, 0, v.h) }
}
function initial(category, v, prev) {
  const fraction = { 沙发: 0.57, 单椅: 0.25, 茶几: 0.34, 边柜: 0.43 }[category] || 0.4
  return {
    x: prev ? prev.x : v.w * 0.52,
    y: prev ? prev.y : v.h * 0.624,
    width: fraction * v.w,
    rotation: 0,
    flipX: false,
    strokes: prev ? prev.strokes : [],
  }
}
function transform(start, points, p, v) {
  const two = start.length >= 2 && points.length >= 2
  const a = two ? middle(start[0], start[1]) : start[0]
  const b = two ? middle(points[0], points[1]) : points[0]
  const result = { ...p, x: clamp(p.x + b.x - a.x, 0, v.w), y: clamp(p.y + b.y - a.y, 0, v.h) }
  if (two) {
    const factor = dist(points[0], points[1]) / Math.max(1, dist(start[0], start[1]))
    result.width = clamp(p.width * factor, v.w * 0.04, v.w * 1.5)
    result.rotation =
      (p.rotation + ((angle(points[0], points[1]) - angle(start[0], start[1])) * 180) / Math.PI) % 360
  }
  return result
}
function paint(ctx, v, room, sku, p, mode, original) {
  const { w, h, k, dx, dy } = v
  ctx.save()
  ctx.translate(dx, dy)
  ctx.scale(k, k)
  ctx.beginPath()
  ctx.rect(0, 0, w, h)
  ctx.clip()
  ctx.drawImage(room, 0, 0, w, h)
  if (p && !original && mode === 'brush') {
    ctx.lineCap = 'round'
    ctx.lineJoin = 'round'
    ctx.strokeStyle = 'rgba(42,105,255,.55)'
    for (const s of p.strokes) {
      ctx.lineWidth = s.size
      ctx.beginPath()
      ctx.moveTo(s.points[0].x, s.points[0].y)
      for (const pt of s.points) ctx.lineTo(pt.x + 0.01, pt.y + 0.01)
      ctx.stroke()
    }
  } else if (p && sku && !original) {
    const width = p.width,
      height = (p.width * sku.height) / sku.width
    ctx.translate(p.x, p.y)
    ctx.rotate((p.rotation * Math.PI) / 180)
    ctx.scale(p.flipX ? -1 : 1, 1)
    ctx.save()
    ctx.translate(0, height * 0.46)
    ctx.scale(width * 0.57, height * 0.15)
    const shadow = ctx.createRadialGradient(0, 0, 0, 0, 0, 1)
    shadow.addColorStop(0, 'rgba(32,17,5,.65)')
    shadow.addColorStop(0.68, 'rgba(38,21,10,.36)')
    shadow.addColorStop(1, 'rgba(32,17,5,0)')
    ctx.fillStyle = shadow
    ctx.fillRect(-1, -1, 2, 2)
    ctx.restore()
    ctx.drawImage(sku, -width / 2, -height / 2, width, height)
    ctx.strokeStyle = '#3168f6'
    ctx.fillStyle = 'white'
    ctx.lineWidth = 1.5 / k
    ctx.strokeRect(-width / 2, -height / 2, width, height)
    for (const x of [-width / 2, width / 2])
      for (const y of [-height / 2, height / 2]) {
        ctx.beginPath()
        ctx.arc(x, y, 4 / k, 0, Math.PI * 2)
        ctx.fill()
        ctx.stroke()
      }
  }
  ctx.restore()
}
module.exports = { fit, point, initial, transform, paint, dist }
