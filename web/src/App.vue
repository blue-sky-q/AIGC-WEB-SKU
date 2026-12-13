<script setup lang="ts">
import { ref, computed, watch, onMounted, onUnmounted } from 'vue'
import {
  LayoutGrid,
  History,
  ClipboardCheck,
  ChevronDown,
  ChevronRight,
  Plus,
  Upload,
  Save,
  Sparkles,
  Search,
  Check,
  Undo2,
  Redo2,
  FlipHorizontal2,
  RotateCw,
  Trash2,
  Minus,
  Maximize,
  Eye,
  MousePointer2,
  Hand,
  Brush,
  X,
  Download,
  ImagePlus,
  ArrowLeft,
  Building2,
  Box,
  CircleHelp,
  RefreshCcw,
  LoaderCircle,
  Scaling,
  FolderOpen,
  ZoomIn,
  LogOut,
  House,
  SlidersHorizontal,
  ArrowUp,
  ArrowDown,
} from 'lucide-vue-next'
import {
  api,
  asset,
  resize,
  tasks,
  type User,
  type Room,
  type Product,
  type Point,
  type Layer,
  type Scene,
  type Task,
  type Engine,
} from './api'
const users = ref<User[]>([]),
  user = ref<User>(),
  rooms = ref<Room[]>([]),
  items = ref<Product[]>([]),
  engines = ref<Engine[]>([])
const rid = ref(''),
  room = computed(() => rooms.value.find((r) => r.id === rid.value)),
  versions = ref<Task[]>([])
const turntable = ref(false)
const downloads = ref(false),
  dialog = ref(''),
  busy = ref(false),
  message = ref(''),
  ready = ref(false),
  startupError = ref('')
const currentPage = window.location.href
const fields = ref({ tenant: '', name: '', password: '' }),
  project = ref({ projectId: '', building: '', project: '', room: '' })
const q = ref(''),
  filter = ref('全部'),
  categories = computed(() => ['全部', ...new Set(items.value.map((i) => i.category))])
const products = computed(() =>
  items.value.filter(
    (i) =>
      (filter.value === '全部' || filter.value === i.category) &&
      [i.spec, i.title, i.code].join(' ').toLowerCase().includes(q.value.trim().toLowerCase()),
  ),
)
const product = (id: string) => items.value.find((i) => i.id === id)
const states: Record<string, string> = {
  DRAFT: '配置草稿',
  QUEUED: '排队中',
  PROCESSING: '生成中',
  FAILED: '生成失败',
  SUCCEEDED: '已生成',
  UNKNOWN: '待核对',
  PENDING: '待审核',
  REJECTED: '已退回',
  APPROVED: '已通过',
}
const date = (ms: number) => new Date(ms).toLocaleString('zh-CN', { hour12: false })
const pending = computed(() => versions.value.filter((t) => t.status === 'PENDING'))
const active = computed(() =>
  versions.value.find((t) => ['QUEUED', 'PROCESSING'].includes(t.status)),
)
const task = ref<Task>(),
  comparison = ref(50),
  reviewNote = ref(''),
  origin = ref('')
let timeout = 0,
  poll = 0
function toast(text: string) {
  message.value = text
  clearTimeout(timeout)
  timeout = window.setTimeout(() => (message.value = ''), 3400)
}
async function run(fn: () => Promise<void>) {
  if (busy.value) return
  busy.value = true
  try {
    await fn()
  } catch (e) {
    toast(e instanceof Error ? e.message : '操作失败')
  } finally {
    busy.value = false
  }
}
async function workspace() {
  const w = await api('/workspace')
  rooms.value = w.rooms
  items.value = w.products
  engines.value = w.engines
  downloads.value = w.downloads
}
async function start() {
  startupError.value = ''
  try {
    await initialize()
  } catch (error) {
    startupError.value = error instanceof Error ? error.message : '工作区暂时不可用'
  }
}
async function initialize() {
  const session = await api('/session')
  if (!Array.isArray(session?.users)) throw new Error('无法验证会话，请在新标签页中重试。')
  users.value = session.users
  user.value = session.user
  if (user.value) {
    await workspace()
    let lastRoom = ''
    try {
      lastRoom = localStorage.getItem('room') || ''
    } catch {
      /* Storage is optional. */
    }
    await openRoom(rooms.value.find((r) => r.id === lastRoom)?.id || rooms.value[0]?.id)
  }
  ready.value = true
}
function reload() {
  location.reload()
}
function login(u: User | typeof fields.value) {
  run(async () => {
    await api('/session', u)
    location.reload()
  })
}
async function history() {
  const roomId = rid.value
  const list = roomId ? await api<Task[]>(tasks + '?roomId=' + roomId) : []
  if (rid.value === roomId) versions.value = list
}
async function openRoom(id: string) {
  clearTimeout(poll)
  dialog.value = ''
  rid.value = id || ''
  try {
    localStorage.setItem('room', rid.value)
  } catch {
    /* Continue without persistence. */
  }
  await history()
  const draft = versions.value.find((t) => t.id === room.value?.draft)
  await background(draft)
  if (active.value) track(active.value.id)
}
async function background(draft?: Task) {
  zoom.value = 1
  pan.value = { x: 0, y: 0 }
  mode.value = 'move'
  scene.value = emptyScene()
  bg.value = undefined
  past.value = []
  future.value = []
  provider.value = 'local'
  if (!room.value?.photo) return
  const image = await load(asset(room.value.photo))
  bg.value = image
  if (draft) restore(draft)
  else if (items.value.length) choose(items.value[0], undefined, false)
}
function restore(t: Task) {
  if (t.photo !== room.value?.photo) {
    toast('该版本使用历史底图，仅支持查看')
    return
  }
  scene.value = readScene(t)
  provider.value = engines.value.some((e) => e.id === t.provider) ? t.provider : 'local'
  dialog.value = ''
  past.value = []
  future.value = []
  mode.value = 'move'
}
function createSpace() {
  run(async () => {
    const id = await api<string>('/rooms', project.value)
    await workspace()
    await openRoom(id)
    project.value = { projectId: '', building: '', project: '', room: '' }
    dialog.value = 'upload'
  })
}
function upload(e: Event) {
  const input = e.target as HTMLInputElement
  const f = input.files?.[0]
  if (!f) return
  input.value = ''
  run(async () => {
    const form = new FormData()
    form.append('file', await resize(f), 'room.jpg')
    await api('/rooms/' + rid.value + '/photo', form)
    await workspace()
    await openRoom(rid.value)
    toast('房间底图已更新')
  })
}
function addSku(e: Event) {
  const data = new FormData(e.target as HTMLFormElement)
  run(async () => {
    const id = await api<string>('/products', data)
    await workspace()
    q.value = ''
    filter.value = '全部'
    dialog.value = ''
    if (bg.value) choose(product(id)!)
    toast('商品已加入家具库')
  })
}
function readScene(t: Task): Scene {
  const { strokes, layers, selected, ...legacy } = JSON.parse(t.placement_json)
  if (layers) return { layers, selected, strokes }
  return {
    layers: [{ ...legacy, skuId: t.sku_id, skuVersion: t.sku_version }],
    selected: 0,
    strokes,
  }
}
function furnitureList(t: Task, short = false) {
  const layers = readScene(t).layers
  const names = layers.map(({ skuId }) => {
    const item = product(skuId)
    return item ? item.title + (short ? '' : ' · ' + item.code) : '商品不可用'
  })
  return short && layers.length > 1 ? names[0] + ' 等 ' + layers.length + ' 件' : names.join('、')
}
const emptyScene = (): Scene => ({ layers: [], selected: 0, strokes: [] })
const scene = ref(emptyScene()),
  p = computed(() => scene.value.layers[scene.value.selected]),
  sku = computed(() => product(p.value?.skuId)),
  images = ref(new Map<Layer, HTMLImageElement>())
const bg = ref<HTMLImageElement>(),
  fg = computed(() => images.value.get(p.value)),
  canvas = ref<HTMLCanvasElement>(),
  stage = ref<HTMLElement>(),
  editor = ref<HTMLElement>()
const W = computed(() => bg.value?.width || 1),
  H = computed(() => bg.value?.height || 1)
const past = ref<string[]>([]),
  future = ref<string[]>([]),
  zoom = ref(1),
  pan = ref({ x: 0, y: 0 }),
  original = ref(false),
  mode = ref('move'),
  brush = ref(5),
  provider = ref('local')
const size = ref({ w: 1, h: 1 }),
  scale = computed(() => Math.min(size.value.w / W.value, size.value.h / H.value) * zoom.value)
const frame = computed(() => ({
  width: W.value * scale.value + 'px',
  height: H.value * scale.value + 'px',
  transform: 'translate(' + pan.value.x + 'px,' + pan.value.y + 'px)',
}))
const selection = computed(() => {
  if (!p.value || !fg.value) return {}
  const d = p.value,
    k = scale.value
  return {
    left: d.x * k + 'px',
    top: d.y * k + 'px',
    width: d.width * k + 'px',
    height: (d.width * k * fg.value.height) / fg.value.width + 'px',
    transform: 'translate(-50%,-50%) rotate(' + d.rotation + 'deg)',
  }
})
const standard = (item: Product) =>
  W.value *
  (item.frames ? 0.32 : { 沙发: 0.57, 单椅: 0.25, 茶几: 0.34, 边柜: 0.43 }[item.category] || 0.4)
const percent = computed(() =>
  sku.value && p.value ? Math.round((p.value.width / standard(sku.value)) * 100) : 100,
)
const clamp = (x: number, max: number, min = 0) => Math.max(min, Math.min(max, x))
const snapshot = () => JSON.stringify(scene.value)
function checkpoint() {
  past.value.push(snapshot())
  if (past.value.length > 45) past.value.shift()
  future.value = []
}
function step(undo = true) {
  const from = undo ? past : future,
    to = undo ? future : past
  if (!from.value.length) return
  to.value.push(snapshot())
  scene.value = JSON.parse(from.value.pop()!)
  mode.value = 'move'
}
function change(kind: string) {
  if (!p.value) return
  checkpoint()
  if (kind === 'angles') {
    p.value.yaw = 0
    p.value.pitch = 0
  }
  if (kind === 'flip') p.value.flipX = !p.value.flipX
  if (kind === 'rotate') p.value.rotation = (p.value.rotation + 15) % 360
  const { layers, selected } = scene.value
  if (kind === 'clear') {
    layers.splice(selected, 1)
    scene.value.selected = Math.max(0, Math.min(selected, layers.length - 1))
    mode.value = 'move'
  }
  if (kind === 'front' || kind === 'back') {
    const next = clamp(selected + (kind === 'front' ? 1 : -1), layers.length - 1)
    layers.splice(next, 0, layers.splice(selected, 1)[0])
    scene.value.selected = next
  }
  if (kind === 'mask') scene.value.strokes = []
}
function selectLayer(index: number) {
  scene.value.selected = index
  mode.value = 'move'
}
watch(
  () => [scene.value.selected, scene.value.layers.length],
  () => {
    const strip = editor.value?.querySelector<HTMLElement>('.layers')
    const current = strip?.querySelector<HTMLElement>('[aria-pressed="true"]')
    if (strip && current) {
      const dx = current.getBoundingClientRect().left - strip.getBoundingClientRect().left
      if (dx < 0) strip.scrollLeft += dx
      else if (dx + current.offsetWidth > strip.clientWidth)
        strip.scrollLeft += dx + current.offsetWidth - strip.clientWidth
    }
  },
  { flush: 'post' },
)
function choose(item: Product, at?: Point, save = true) {
  if (!bg.value) {
    dialog.value = room.value ? 'upload' : 'rooms'
    return
  }
  const layers = scene.value.layers
  if (layers.length >= 12) return toast('最多摆放 12 件，请先移除一件家具')
  if (save) checkpoint()
  const n = layers.length
  layers.push({
    skuId: item.id,
    x: at?.x ?? W.value * [0.52, 0.24, 0.77, 0.5][n % 4],
    y: at?.y ?? H.value * ([0.624, 0.7, 0.7, 0.82][n % 4] - Math.floor(n / 4) * 0.15),
    width: standard(item),
    rotation: 0,
    yaw: 0,
    pitch: 0,
    flipX: false,
  })
  selectLayer(n)
}
async function load(src: string) {
  const im = new Image()
  im.src = src
  let timer = 0
  try {
    await Promise.race([
      im.decode(),
      new Promise<never>((_, fail) => {
        timer = window.setTimeout(() => fail(new Error('timeout')), 20000)
      }),
    ])
    return im
  } catch {
    throw new Error('图片加载失败，请检查连接后重试。')
  } finally {
    window.clearTimeout(timer)
  }
}
function viewSrc(l: Layer) {
  if (!l.yaw && !l.pitch) return asset(product(l.skuId)?.image || '')
  return '/api/v1/products/' + l.skuId + '/view?yaw=' + (l.yaw || 0) + '&pitch=' + (l.pitch || 0)
}
const viewsPending = computed(() =>
  scene.value.layers.some((l) => images.value.get(l)?.getAttribute('src') !== viewSrc(l)),
)
const reloadViews = ref(0),
  viewError = ref(false)
const axes = computed(() => [
  {
    key: 'yaw' as const,
    label: '左右转向',
    max: sku.value?.frames ? 180 : 45,
    step: sku.value?.frames ? 15 : 1,
  },
  {
    key: 'pitch' as const,
    label: '俯仰',
    max: sku.value?.frames ? 12 : 30,
    step: sku.value?.frames ? 12 : 1,
  },
])
// Keep the last decoded view visible while dragging. Ignore late responses after
// switching angles, undoing or removing a layer (including duplicate SKUs).
watch(
  [() => scene.value.layers.map((l) => [l, viewSrc(l)] as const), reloadViews],
  ([entries], _, cleanup) => {
    let cancelled = false
    viewError.value = false
    const current = new Set(entries.map(([layer]) => layer))
    for (const layer of images.value.keys()) if (!current.has(layer)) images.value.delete(layer)
    const timer = window.setTimeout(() => {
      const requests = new Map<string, Promise<HTMLImageElement>>()
      for (const [layer, src] of entries) {
        if (images.value.get(layer)?.getAttribute('src') === src) continue
        if (!requests.has(src)) requests.set(src, load(src))
        requests
          .get(src)!
          .then((im) => {
            if (!cancelled) images.value.set(layer, im)
          })
          .catch(() => {
            if (!cancelled) viewError.value = true
          })
      }
    }, 60)
    cleanup(() => {
      cancelled = true
      window.clearTimeout(timer)
    })
  },
)
function draw() {
  const c = canvas.value,
    b = bg.value
  if (!b || !c) return
  if (c.width !== b.width || c.height !== b.height) {
    c.width = b.width
    c.height = b.height
  }
  const g = c.getContext('2d')!
  g.drawImage(b, 0, 0)
  if (original.value) return
  if (mode.value === 'brush') {
    g.strokeStyle = '#2971ff88'
    g.lineCap = 'round'
    g.lineJoin = 'round'
    for (const s of scene.value.strokes) {
      g.lineWidth = s.size
      g.beginPath()
      g.moveTo(s.points[0].x, s.points[0].y)
      for (const pt of s.points) g.lineTo(pt.x + 0.01, pt.y + 0.01)
      g.stroke()
    }
    return
  }
  for (const layer of scene.value.layers) {
    const image = images.value.get(layer)
    if (image) drawLayer(g, layer, image)
  }
}
function drawLayer(g: CanvasRenderingContext2D, d: Layer, f: HTMLImageElement) {
  const w = d.width,
    h = (w * f.height) / f.width
  g.save()
  g.translate(d.x, d.y)
  g.rotate((d.rotation * Math.PI) / 180)
  g.scale(d.flipX ? -1 : 1, 1)
  g.save()
  g.translate(0, h * 0.46)
  g.scale(w * 0.57, h * 0.15)
  const shade = g.createRadialGradient(0, 0, 0, 0, 0, 1)
  shade.addColorStop(0, '#201105a5')
  shade.addColorStop(0.68, '#26150a5c')
  shade.addColorStop(1, '#20110500')
  g.fillStyle = shade
  g.fillRect(-1, -1, 2, 2)
  g.restore()
  g.drawImage(f, -w / 2, -h / 2, w, h)
  g.restore()
}
watch([canvas, bg, images, scene, original, mode], draw, { deep: true, flush: 'post' })
function coords(e: MouseEvent) {
  const box = canvas.value!.getBoundingClientRect()
  return {
    x: clamp((e.clientX - box.left) / scale.value, W.value),
    y: clamp((e.clientY - box.top) / scale.value, H.value),
  }
}
let drag: { kind: string; pt: Point; start: Point; w: number; a: number } | undefined
function down(e: PointerEvent, kind: string) {
  if (!canvas.value || e.button !== 0 || drag) return
  if (mode.value === 'hand') kind = 'hand'
  const pt = coords(e)
  if (kind === 'none' && e.target === canvas.value) {
    const { layers } = scene.value
    for (let i = layers.length - 1; i >= 0; i--) {
      const l = layers[i],
        im = images.value.get(l)
      if (!im) continue
      const angle = (l.rotation * Math.PI) / 180,
        x = pt.x - l.x,
        y = pt.y - l.y
      if (
        Math.abs(x * Math.cos(angle) + y * Math.sin(angle)) <= l.width / 2 &&
        Math.abs(y * Math.cos(angle) - x * Math.sin(angle)) <= (l.width * im.height) / im.width / 2
      ) {
        selectLayer(i)
        kind = 'move'
        break
      }
    }
  }
  const d = p.value
  if (kind !== 'hand' && (!d || kind === 'none')) return
  if (kind !== 'hand') checkpoint()
  drag = {
    kind,
    pt: kind === 'hand' ? { x: e.clientX, y: e.clientY } : pt,
    start: kind === 'hand' ? { ...pan.value } : { x: d!.x, y: d!.y },
    w: d?.width || 0,
    a: d?.rotation || 0,
  }
  if (kind === 'brush')
    scene.value.strokes.push({ size: Math.max(1, (W.value * brush.value) / 100), points: [pt] })
  stage.value!.setPointerCapture(e.pointerId)
}
function move(e: PointerEvent) {
  if (!drag) return
  const { kind, pt, start, w, a } = drag
  if (kind === 'hand') {
    pan.value = {
      x: clamp(start.x + e.clientX - pt.x, size.value.w * 0.7, -size.value.w * 0.7),
      y: clamp(start.y + e.clientY - pt.y, size.value.h * 0.7, -size.value.h * 0.7),
    }
    return
  }
  const d = p.value
  if (!d) return
  const { x, y } = coords(e)
  if (kind === 'move') {
    d.x = clamp(start.x + x - pt.x, W.value)
    d.y = clamp(start.y + y - pt.y, H.value)
  }
  if (kind === 'scale')
    d.width = clamp(
      (w * Math.hypot(x - d.x, y - d.y)) / Math.max(1, Math.hypot(pt.x - d.x, pt.y - d.y)),
      W.value * 1.5,
      W.value * 0.05,
    )
  if (kind === 'rotate')
    d.rotation =
      Math.round(
        a + ((Math.atan2(y - d.y, x - d.x) - Math.atan2(pt.y - d.y, pt.x - d.x)) * 180) / Math.PI,
      ) % 360
  if (kind === 'brush') scene.value.strokes.at(-1)!.points.push({ x, y })
}
function drop(e: DragEvent) {
  const i = product(e.dataTransfer?.getData('text/plain') || '')
  if (i && bg.value) choose(i, coords(e))
}
function zoomBy(n: number) {
  zoom.value = n ? clamp(Math.round((zoom.value + n) * 10) / 10, 3, 0.5) : 1
  if (zoom.value <= 1) pan.value = { x: 0, y: 0 }
}
function fullscreen() {
  if (document.fullscreenElement) document.exitFullscreen()
  else editor.value?.requestFullscreen()
}
const observer = new ResizeObserver((entries) => {
  const b = entries[0].contentRect
  size.value = { w: b.width, h: b.height }
})
watch(stage, (el) => {
  observer.disconnect()
  if (el) observer.observe(el)
})
function keys(e: KeyboardEvent) {
  if (e.key === 'Escape') {
    dialog.value = ''
    return
  }
  if (dialog.value || /INPUT|TEXTAREA|SELECT/.test((e.target as HTMLElement)?.tagName)) return
  if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'z') {
    e.preventDefault()
    step(!e.shiftKey)
  }
  if (e.key === 'Delete') change('clear')
}
onMounted(() => {
  run(start)
  window.addEventListener('keydown', keys)
})
onUnmounted(() => {
  observer.disconnect()
  clearTimeout(poll)
  window.removeEventListener('keydown', keys)
})
function result(t: Task, from = '') {
  task.value = t
  comparison.value = readScene(t).layers.length > 1 ? 10 : 38
  reviewNote.value = ''
  origin.value = from
  dialog.value = 'result'
}
function track(id: string) {
  clearTimeout(poll)
  const current = rid.value
  const tick = async () => {
    try {
      const t = await api<Task>(tasks + '/' + id)
      if (current !== rid.value) return
      if (['QUEUED', 'PROCESSING'].includes(t.status)) {
        poll = window.setTimeout(tick, 1200)
        return
      }
      await history()
      if (current === rid.value) result(t)
    } catch {
      toast('任务状态暂不可用，请从方案记录查看')
      await history()
    }
  }
  poll = window.setTimeout(tick, 750)
}
function submit(draft = false, retry?: Task) {
  if (!room.value) return
  if (document.fullscreenElement) document.exitFullscreen()
  if (!draft && !retry && scene.value.strokes.length && provider.value === 'local') {
    dialog.value = 'engine'
    return
  }
  if (!draft && provider.value !== 'local' && dialog.value !== 'engine' && !retry) {
    dialog.value = 'engine'
    return
  }
  run(async () => {
    const requestKey = crypto.randomUUID()
    const t = retry
      ? await api<Task>(tasks + '/' + retry.id + '/retry', { requestKey })
      : await api<Task>(tasks + (draft ? '/draft' : ''), {
          projectId: room.value!.project_id,
          roomId: rid.value,
          skuId: sku.value!.id,
          roomImageId: room.value!.photo,
          placement: scene.value,
          provider: provider.value,
          requestKey,
        })
    dialog.value = ''
    if (room.value?.id === t.room_id) room.value.draft = t.id
    await history()
    if (draft) toast('草稿已保存到当前房间')
    else track(t.id)
  })
}
function decide(action: string) {
  const t = task.value!
  run(async () => {
    await api(tasks + '/' + t.id + '/' + (action === 'submit' ? 'confirm' : 'review'), {
      approve: action === 'yes',
      note: reviewNote.value,
    })
    await workspace()
    await history()
    task.value = versions.value.find((v) => v.id === t.id)
    toast(
      action === 'submit'
        ? '已提交设计主管审核'
        : action === 'yes'
          ? '已采用此方案'
          : '已退回设计师',
    )
  })
}
function show(name: string) {
  if (document.fullscreenElement) document.exitFullscreen()
  if (name === 'sku') turntable.value = false
  dialog.value = name
  if (name === 'versions' || name === 'review')
    run(async () => {
      await workspace()
      await history()
    })
}
function edit(t: Task) {
  restore(t)
}
const titles: Record<string, string> = {
  versions: '方案记录',
  review: '审核中心',
  account: '账号与工作区',
  rooms: '项目与房间',
  upload: '上传房间图',
  sku: '新增家具',
  result: '效果图详情',
  help: '试摆指南',
  engine: '生成设置',
}
const engineName = (key: string) =>
  ({ local: '本地合成', openai: 'OpenAI', seedream: 'Seedream' })[key] || key
</script>

<template>
  <section class="login" v-if="startupError" role="alert">
    <h3>好房配 · 未能打开工作区</h3>
    <p>{{ startupError }}</p>
    <button class="primary" :disabled="busy" @click="run(start)">重新加载</button>
    <a :href="currentPage" target="_blank" rel="noopener">在新标签页打开</a>
  </section>
  <div v-else-if="!ready" class="center">正在加载工作区…</div>
  <form v-else-if="!user" class="login" @submit.prevent="login(fields)">
    <h2>好房配 · 登录工作台</h2>
    <input v-model="fields.tenant" placeholder="企业" required /><input
      v-model="fields.name"
      placeholder="账号"
      required
    /><input type="password" v-model="fields.password" placeholder="密码" required />
    <button class="primary">登录</button>
  </form>
  <template v-else>
    <header>
      <div class="brand">
        <svg viewBox="0 0 38 38" fill="none">
          <path d="M3 15 19 3l16 12v18H23V21h-8v12H3z" fill="#3266ff" />
          <path
            d="m9 19 10-7 10 7"
            stroke="white"
            stroke-width="3.1"
            stroke-linejoin="round"
            stroke-linecap="round"
          /></svg
        >好房配
      </div>
      <nav>
        <button class="navActive" @click="dialog = ''"><LayoutGrid />设计工作台</button>
        <button @click="show('versions')"><History />方案记录</button>
        <button @click="show('review')">
          <ClipboardCheck />审核中心<i v-if="pending.length">{{ pending.length }}</i>
        </button>
      </nav>
      <div class="grow"></div>
      <button title="试摆指南" class="plain help" @click="show('help')"><CircleHelp /></button
      ><em></em>
      <button class="account plain" @click="show('account')">
        <span class="avatar">{{ user.name[0] }}</span><span>{{ user.name }}</span
        ><small>{{ user.manager ? '设计主管' : '设计师' }}</small
        ><ChevronDown />
      </button>
    </header>
    <main>
      <div class="bar">
        <button class="plain crumbs" @click="show('rooms')" :title="room?.building">
          <FolderOpen />{{ room?.project || '新建项目' }}<ChevronRight v-if="room" />{{ room?.title
          }}<ChevronDown />
        </button>
        <div class="grow"></div>
        <button @click="show(room ? 'upload' : 'rooms')"><Upload />上传房间图</button>
        <button @click="submit(true)" :disabled="!sku || viewsPending || busy">
          <Save />保存草稿
        </button>
        <button
          class="primary"
          @click="submit()"
          :disabled="!sku || viewsPending || busy || !!active"
        >
          <LoaderCircle class="spin" v-if="active" /><Sparkles v-else />{{
            active ? '生成中…' : '生成效果图'
          }}
        </button>
      </div>
      <div class="layout">
        <aside>
          <div class="row">
            <h3><Box />家具库</h3>
            <div class="grow"></div>
            <button class="add" title="新增家具" @click="show('sku')"><Plus /></button>
          </div>
          <label class="search"
            ><Search /><input placeholder="搜索家具名称或 SKU" v-model="q" /><button
              v-if="q"
              @click="q = ''"
              class="plain"
            >
              <X /></button
          ></label>
          <div class="filters">
            <button
              v-for="c in categories"
              :key="c"
              :class="{ on: filter === c }"
              @click="filter = c"
            >
              {{ c }}
            </button>
          </div>
          <div class="grid">
            <button
              v-for="i in products"
              :key="i.id"
              :class="['tile', { chosen: sku?.id === i.id }]"
              :title="'添加到房间 · ' + i.title"
              @click="choose(i)"
              draggable="true"
              @dragstart="$event.dataTransfer!.setData('text/plain', i.id)"
            >
              <div class="thumb">
                <strong v-if="i.frames" class="viewTag">360°</strong>
                <img :src="asset(i.image)" :alt="i.title" draggable="false" /><span
                  v-if="sku?.id === i.id"
                  ><Check
                /></span>
              </div>
              <b>{{ i.title }}</b><small>{{ i.code }}</small>
            </button>
            <p v-if="!products.length">暂无匹配家具</p>
          </div>
        </aside>
        <section ref="editor">
          <div class="toolbar">
            <button title="选择并移动家具" :class="{ on: mode === 'move' }" @click="mode = 'move'">
              <MousePointer2 :fill="mode === 'move' ? 'currentColor' : 'none'" />
            </button>
            <button title="平移画布" :class="{ on: mode === 'hand' }" @click="mode = 'hand'">
              <Hand />
            </button>
            <em></em>
            <button title="撤销" @click="step()" :disabled="!past.length"><Undo2 /></button>
            <button title="重做" @click="step(false)" :disabled="!future.length"><Redo2 /></button>
            <em></em>
            <button title="水平翻转" :disabled="!p" @click="change('flip')">
              <FlipHorizontal2 /><span>翻转</span>
            </button>
            <button title="旋转 15°" :disabled="!p" @click="change('rotate')">
              <RotateCw /><span>旋转</span>
            </button>
            <button title="移除家具" :disabled="!p" @click="change('clear')">
              <Trash2 /><span>删除</span>
            </button>
            <em></em>
            <button
              title="涂抹旧家具区域，使用 AI 修复"
              :disabled="!p"
              :class="{ on: mode === 'brush' }"
              @click="mode = mode === 'brush' ? 'move' : 'brush'"
            >
              <Brush /><span>蒙版</span>
            </button>
            <div class="grow"></div>
            <button title="缩小画布" @click="zoomBy(-0.1)"><Minus /></button
            ><button title="适应窗口" @click="zoomBy(0)">{{ Math.round(zoom * 100) }}%</button
            ><button title="放大画布" @click="zoomBy(0.1)"><Plus /></button><em></em>
            <button title="全屏" @click="fullscreen"><Maximize /></button>
          </div>
          <div
            class="stage"
            ref="stage"
            @dragover.prevent
            @drop.prevent="drop"
            @pointermove="move"
            @pointerup="drag = undefined"
            @pointercancel="drag = undefined"
            @lostpointercapture="drag = undefined"
            @pointerdown="down($event, mode === 'brush' ? 'brush' : 'none')"
            :class="mode"
          >
            <div v-if="bg" class="frame" :style="frame">
              <canvas ref="canvas"></canvas>
              <div
                v-if="p && fg && !original && mode === 'move'"
                class="selection"
                :style="selection"
                @pointerdown.stop.prevent="down($event, 'move')"
              >
                <div
                  v-for="n in 4"
                  :key="n"
                  class="corner"
                  @pointerdown.stop.prevent="down($event, 'scale')"
                ></div>
                <button
                  title="拖动旋转"
                  class="turn"
                  @pointerdown.stop.prevent="down($event, 'rotate')"
                >
                  <RotateCw />
                </button>
              </div>
            </div>
            <button v-else @click="show(room ? 'upload' : 'rooms')">
              <ImagePlus />{{ room ? '上传房间图' : '新建项目与房间' }}
            </button>
            <button
              v-if="bg"
              class="compare"
              @pointerdown.stop.prevent="
                original = true
                ;($event.currentTarget as HTMLElement).setPointerCapture($event.pointerId)
              "
              @lostpointercapture="original = false"
              @pointerup="original = false"
              @keydown.space="original = true"
              @keyup.space="original = false"
            >
              <Eye />{{ original ? '房间原图' : '按住看原图' }}
            </button>
          </div>
          <div v-if="scene.layers.length && mode !== 'brush'" class="layerBar">
            <b>已摆 {{ scene.layers.length }} 件</b>
            <div class="layers">
              <button
                v-for="(layer, i) in scene.layers"
                :key="i"
                :aria-pressed="scene.selected === i"
                @click="selectLayer(i)"
              >
                <img :src="images.get(layer)?.src || asset(product(layer.skuId)!.image)" alt="" />
                {{ i + 1 }} · {{ product(layer.skuId)?.title }}
              </button>
            </div>
            <button title="后移一层" :disabled="!scene.selected" @click="change('back')">
              <ArrowDown />
            </button>
            <button
              title="前移一层"
              :disabled="scene.selected === scene.layers.length - 1"
              @click="change('front')"
            >
              <ArrowUp />
            </button>
          </div>
          <div class="angleRow" v-if="sku && p && mode !== 'brush'">
            <strong
              :title="sku.frames ? '24 个方向，3 档俯仰' : '基于正面图做透视微调，无法显示背面'"
              >{{ sku.frames ? '360° 视图' : '单图透视' }}</strong
            >
            <label v-for="axis in axes" :key="axis.key">
              {{ axis.label }}
              <input
                type="range"
                :aria-label="axis.label"
                :min="-axis.max"
                :max="axis.max"
                :step="axis.step"
                :value="p[axis.key] || 0"
                @pointerdown="checkpoint"
                @keydown="checkpoint"
                @input="p[axis.key] = Number(($event.target as HTMLInputElement).value)"
              />
              <output>{{ p[axis.key] || 0 }}°</output>
            </label>
            <button v-if="viewError" class="plain" @click="reloadViews++">加载失败，重试</button>
            <button v-else class="plain" :disabled="!p.yaw && !p.pitch" @click="change('angles')">
              角度归零
            </button>
          </div>
          <div class="inspector" v-if="mode === 'brush' && p">
            <b>涂抹旧家具</b><span class="sub">画笔</span
            ><input type="range" min="1" max="18" v-model.number="brush" />
            <button @click="change('mask')">清空蒙版</button>
            <div class="grow"></div>
            <button class="primary" @click="mode = 'move'">完成</button>
          </div>
          <div class="inspector" v-else-if="sku && p">
            <div class="mini"><img :src="fg?.src || asset(sku.image)" /></div>
            <div class="details">
              <b>{{ sku.title }}</b><small>{{ sku.code }}</small>
              <p>{{ sku.spec }}</p>
            </div>
            <div class="grow"></div>
            <label class="range"
              ><Scaling />缩放<input
                aria-label="家具缩放"
                type="range"
                :value="percent"
                min="20"
                max="220"
                @pointerdown="checkpoint"
                @keydown="checkpoint"
                @input="
                  p.width =
                    (standard(sku) * Number(($event.target as HTMLInputElement).value)) / 100
                "
              /><span>{{ percent }}%</span></label
            >
            <em></em
            ><button title="生成设置" class="plain" @click="show('engine')">
              <SlidersHorizontal />{{ engineName(provider) }}<ChevronDown />
            </button>
          </div>
          <div class="inspector" v-else>请从家具库选择一件家具进行试摆</div>
        </section>
      </div>
    </main>
  </template>
  <div v-if="dialog && user" class="backdrop" @click.self="dialog = ''">
    <article :class="{ wide: dialog === 'result' }">
      <div class="row heading">
        <button v-if="dialog === 'result' && origin" class="plain" @click="dialog = origin">
          <ArrowLeft />
        </button>
        <h3>{{ titles[dialog] }}</h3>
        <div class="grow"></div>
        <button title="关闭" class="plain" @click="dialog = ''"><X /></button>
      </div>
      <template v-if="dialog === 'account'">
        <p>{{ user.tenant }} · {{ user.name }} · {{ user.manager ? '设计主管' : '设计师' }}</p>
        <p v-if="users.length">演示角色切换会重新载入工作区，请先保存草稿。</p>
        <button class="entry" v-for="u in users" :key="u.name" @click="login(u)">
          {{ u.tenant }} · {{ u.name }}<small>{{ u.manager ? '设计主管' : '设计师' }}</small
          ><Check v-if="user.name === u.name" />
        </button>
        <button v-if="!users.length" @click="api('/session', undefined, 'DELETE').then(reload)">
          <LogOut />退出登录
        </button>
        <div v-if="downloads" class="downloads">
          <h4>版本下载</h4>
          <a href="/api/v1/downloads/source.zip">源码 ZIP</a
          ><a href="/api/v1/downloads/studio.jar">运行包 JAR</a
          ><a href="/api/v1/downloads/README.md">方案及说明</a>
        </div>
      </template>
      <template v-if="dialog === 'rooms'">
        <button v-for="r in rooms" :key="r.id" class="entry" @click="run(() => openRoom(r.id))">
          <House />
          <div>
            {{ r.project }} · {{ r.title }}
            <p>{{ r.building }}</p>
          </div>
          <Check v-if="r.id === rid" />
        </button>
        <form @submit.prevent="createSpace">
          <h4>新建房间</h4>
          <select v-model="project.projectId">
            <option value="">新建房源与项目</option>
            <option
              v-for="r in rooms.filter(
                (x, i) => rooms.findIndex((y) => y.project_id === x.project_id) === i,
              )"
              :key="r.project_id"
              :value="r.project_id"
            >
              {{ r.project }} · {{ r.building }}
            </option>
          </select>
          <template v-if="!project.projectId"
            ><input
              v-model.trim="project.building"
              placeholder="房源地址 / 编号"
              maxlength="100"
              required /><input
              v-model.trim="project.project"
              placeholder="项目名称"
              maxlength="80"
              required
          /></template>
          <input
            v-model.trim="project.room"
            placeholder="房间名称，如 主卧"
            required
            maxlength="50"
          /><button class="primary" :disabled="busy">创建并上传房间图</button>
        </form>
      </template>
      <template v-if="dialog === 'upload'">
        <p>{{ room?.building }} · {{ room?.title }}</p>
        <label class="upload"
          ><ImagePlus />选择房间照片<input
            type="file"
            accept="image/jpeg,image/png"
            @change="upload"
            :disabled="busy"
          /><small>JPG / PNG，最大 25 MB</small></label
        >
        <p>建议平视拍摄，保留完整地面。上传前会将长边限制在 1536 像素，请避开人脸和个人物品。</p>
        <p v-if="room?.photo">更换底图会清空当前摆放和采用标记，历史版本仍可查看。</p>
      </template>
      <form v-if="dialog === 'sku'" @submit.prevent="addSku">
        <input required name="title" placeholder="家具名称" maxlength="80" /><input
          required
          name="code"
          placeholder="唯一 SKU 编号"
          maxlength="40"
        />
        <input required name="category" list="cats" placeholder="分类" maxlength="30" /><datalist
          id="cats"
        >
          <option v-for="c in categories.slice(1)" :key="c">{{ c }}</option>
        </datalist>
        <input required name="spec" placeholder="颜色、材质与尺寸" maxlength="100" />
        <label class="check"
          ><input name="turntable" type="checkbox" value="true" v-model="turntable" />导入 360°
          多视角图集</label
        >
        <small v-if="turntable"
          >8 列 × 9 行透明 PNG，单格 64–352 像素见方。每组从正面向右每 15°
          一张，依次为默认、低视角、高视角，最大 12 MB。</small
        >
        <small v-else>透明底 PNG 或纯白底商品图，最大 12 MB</small
        ><input type="file" required name="file" accept="image/png,image/jpeg" />
        <label v-if="!turntable" class="check"
          ><input
            type="checkbox"
            name="cutout"
            value="true"
          />移除纯白背景并裁边（浅色商品可能被误删）</label
        >
        <button class="primary" :disabled="busy">加入家具库</button>
      </form>
      <template v-if="dialog === 'engine'">
        <button v-for="e in engines" :key="e.id" class="entry" @click="provider = e.id">
          {{ engineName(e.id) }}
          <small>{{ e.model }} · {{ e.cost === null ? '价格待核对' : '预计 ¥' + e.cost }}</small
          ><Check v-if="provider === e.id" />
        </button>
        <p v-if="provider === 'local'">
          本地合成使用原始商品图和接触阴影，不会清除旧家具，也不会调用外部模型。
        </p>
        <p v-if="engines.length === 1">
          当前未配置云端模型。启用 AI 修复需要在服务端配置模型和密钥。
        </p>
        <p v-if="provider !== 'local'">
          AI
          只修复涂抹区域，随后叠加商品图。生成会将房间图及蒙版发送给所选供应商，可能产生费用。请确认已获授权。
        </p>
        <button
          v-if="provider === 'local' && scene.strokes.length"
          @click="
            change('mask');
            dialog = ''
          "
        >
          清除蒙版并返回
        </button>
        <button
          v-else-if="provider !== 'local' && !scene.strokes.length"
          @click="
            mode = 'brush';
            dialog = ''
          "
        >
          去涂抹旧家具
        </button>
        <button v-else class="primary" :disabled="busy || !!active" @click="submit()">
          确认生成效果图
        </button>
      </template>
      <template v-if="dialog === 'versions' || dialog === 'review'">
        <p>{{ room?.project }} · {{ room?.title }}{{ dialog === 'review' ? ' · 待审方案' : '' }}</p>
        <p v-if="!(dialog === 'review' ? pending : versions).length">
          当前房间暂无{{ dialog === 'review' ? '待审核的方案' : '已保存的版本' }}。
        </p>
        <button
          class="entry"
          v-for="t in dialog === 'review' ? pending : versions"
          :key="t.id"
          @click="result(t, dialog)"
        >
          <img :src="asset(t.output_asset || product(t.sku_id)!.image)" />
          <div>
            {{ furnitureList(t, true) }} · {{ states[t.status] }}
            <p>{{ t.created_by }} · {{ date(t.created_at) }}</p>
          </div>
          <small v-if="room?.adopted === t.id">已采用</small><ChevronRight />
        </button>
      </template>
      <template v-if="dialog === 'result' && task">
        <div v-if="task.output_asset" class="reveal">
          <img :src="asset(task.output_asset)" /><img
            class="before"
            :src="asset(task.photo)"
            :style="{ clipPath: 'inset(0 ' + (100 - comparison) + '% 0 0)' }"
          />
          <span>原图</span><span>效果图</span>
          <div class="divider" :style="{ left: comparison + '%' }"><b>‹ ›</b></div>
          <input type="range" min="0" max="100" aria-label="原图对比" v-model.number="comparison" />
        </div>
        <img v-else class="draftPhoto" :src="asset(task.photo)" alt="历史房间底图" />
        <div class="row info">
          <img :src="asset(product(task.sku_id)!.image)" />
          <div>
            <b>{{ furnitureList(task) }}</b>
            <p>
              {{ task.created_by }} · {{ date(task.created_at) }} · {{ engineName(task.provider) }}
              {{ task.duration_ms ? (task.duration_ms / 1000).toFixed(1) + 's' : '' }}
              {{ task.estimated_cost != null ? '预计 ¥' + task.estimated_cost : '' }}
            </p>
          </div>
          <div class="grow"></div>
          <b>{{ room?.adopted === task.id ? '已采用' : states[task.status] }}</b>
        </div>
        <p v-if="task.status === 'DRAFT'">
          上方为保存时的房间原图，点击「继续编辑」可还原家具摆放。
        </p>
        <p v-if="task.note">{{ task.reviewer || '系统' }} · {{ task.note }}</p>
        <p v-if="task.status === 'PENDING' && !user.manager">
          等待设计主管审核。{{ users.length ? '可在右上角账号菜单切换主管体验审核。' : '' }}
        </p>
        <p v-if="task.photo !== room?.photo">使用历史底图，此版仅供回看。</p>
        <template v-if="task.status === 'PENDING' && user.manager && user.name !== task.created_by">
          <textarea
            v-model="reviewNote"
            maxlength="300"
            placeholder="审核意见（退回时必填）"
          ></textarea>
          <div class="actions">
            <button @click="decide('no')" :disabled="busy">退回修改</button
            ><button
              class="primary"
              @click="decide('yes')"
              :disabled="busy || task.photo !== room?.photo"
            >
              通过并采用
            </button>
          </div>
        </template>
        <div v-else class="actions">
          <a
            v-if="task.output_asset"
            :download="'好房配-' + task.id + '.png'"
            :href="asset(task.output_asset)"
            ><Download />下载</a
          >
          <template v-if="task.photo === room?.photo">
            <button @click="edit(task)">继续编辑</button>
            <button
              v-if="task.output_asset || task.status === 'FAILED'"
              :disabled="busy || !!active"
              @click="
                task.provider === 'local' ? submit(false, task) : (edit(task), show('engine'))
              "
            >
              <RefreshCcw />重新生成
            </button>
            <button
              class="primary"
              v-if="task.status === 'SUCCEEDED' && task.created_by === user.name"
              :disabled="busy"
              @click="decide('submit')"
            >
              提交审核
            </button>
          </template>
        </div>
      </template>
      <template v-if="dialog === 'help'">
        <h4>如何试摆</h4>
        <p>
          选择项目和房间，上传实景照片。带 360°
          标识的家具可切换侧面、背面及三档俯仰。单张照片只能调整可见面的透视。从家具库点选或拖入商品，每次新增一件，最多
          12
          件。点画面或下方清单切换家具，箭头可调整前后顺序。拖动蓝框调整位置，拖动四角等比缩放，顶部手柄控制旋转。
        </p>
        <p>
          保存草稿可保留摆放。生成后拖动分隔线对比原图，在方案记录中可切换版本并提交审核。主管通过后，该房间会标记采用的版本。
        </p>
        <p>示例房间及家具为 AI 生成的演示素材。效果图仅供视觉参考，采购前请核对商品和现场尺寸。</p>
        <p v-if="users.length">当前为演示环境，可切换账号。请勿上传敏感照片。</p>
      </template>
    </article>
  </div>
  <div v-if="message" role="status" class="toast">{{ message }}</div>
</template>
