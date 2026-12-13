export type User = { tenant: string; name: string; manager: boolean }
export type Product = {
  id: string
  code: string
  title: string
  spec: string
  image: string
  frames: number
  category: string
}
export type Room = {
  id: string
  building: string
  project_id: string
  project: string
  title: string
  photo: string
  draft: string
  adopted: string
}
export type Point = { x: number; y: number }
export type Layer = Point & {
  skuId: string
  skuVersion?: number
  width: number
  rotation: number
  yaw?: number
  pitch?: number
  flipX: boolean
}
export type Scene = {
  layers: Layer[]
  selected: number
  strokes: { size: number; points: Point[] }[]
}
export type Task = {
  id: string
  room_id: string
  sku_id: string
  sku_version: number
  photo: string
  placement_json: string
  status: string
  output_asset: string
  created_at: number
  created_by: string
  provider: string
  model_name: string
  estimated_cost: number | null
  duration_ms: number
  note: string
  reviewer: string
}
export type Engine = { id: string; model: string; cost: number | null }
export const asset = (id: string) => '/api/v1/assets/' + id
export const tasks = '/ai-renders'
export async function api<T = any>(url: string, data?: unknown, method?: string): Promise<T> {
  const form = data instanceof FormData
  const controller = new AbortController()
  const timer = window.setTimeout(() => controller.abort(), data ? 90000 : 15000)
  try {
    const res = await fetch('/api/v1' + url, {
      signal: controller.signal,
      credentials: 'same-origin',
      method: method || (data ? 'POST' : 'GET'),
      headers: { 'X-Studio': 'studio', ...(!form ? { 'Content-Type': 'application/json' } : {}) },
      body: form ? data : JSON.stringify(data),
    })
    if (res.headers.get('content-type')?.includes('text/html'))
      throw new Error('预览需要验证身份。请在已登录 ChatGPT 的浏览器中打开此页面。')
    if (res.status === 401 && url !== '/session')
      throw new Error('浏览器未能保持会话。请在新标签页打开，或允许此站点使用 Cookie 后重试。')
    const value = res.headers.get('content-type')?.includes('json')
      ? await res.json()
      : await res.text()
    if (!res.ok)
      throw new Error(value.message || (res.status === 413 ? '文件过大' : '请求失败，请稍后再试'))
    return value
  } catch (error) {
    if (controller.signal.aborted)
      throw new Error(data ? '请求超时，请先检查操作是否成功。' : '服务器响应超时，请重试。')
    if (error instanceof TypeError) throw new Error('无法连接服务器，请检查网络后重试。')
    throw error
  } finally {
    window.clearTimeout(timer)
  }
}
export async function resize(file: File) {
  if (!file || file.size > 25 * 1024 * 1024 || !['image/jpeg', 'image/png'].includes(file.type))
    throw Error('请选择 25 MB 以内的 JPG 或 PNG')
  const im = await createImageBitmap(file)
  const c = document.createElement('canvas'),
    ratio = Math.min(1, 1536 / Math.max(im.width, im.height))
  c.width = Math.round(im.width * ratio)
  c.height = Math.round(im.height * ratio)
  const g = c.getContext('2d')!
  g.fillStyle = 'white'
  g.fillRect(0, 0, c.width, c.height)
  g.drawImage(im, 0, 0, c.width, c.height)
  im.close()
  return new Promise<Blob>((ok, fail) =>
    c.toBlob((b) => (b ? ok(b) : fail(Error('图片读取失败'))), 'image/jpeg', 0.94),
  )
}
