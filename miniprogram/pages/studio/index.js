const api = require('../../lib/api')
const ui = require('../../lib/ui')
const geo = require('../../lib/placement')

Page({
  data: {
    screen: 'loading',
    yaw: 0,
    pitch: 0,
    labels: [],
    selected: 0,
    busy: false,
    error: '',
    users: [],
    rooms: [],
    room: null,
    sku: null,
    mode: 'move',
    brush: 5,
    engineIndex: 0,
    engineLabels: [],
    categories: [],
    category: '全部',
    query: '',
    tiles: [],
    active: '',
    canUndo: false,
    canRedo: false,
    compare: false,
  },
  onReady() {
    this.start()
  },
  onShow() {
    this.hidden = false
    const app = getApp()
    if (app.globalData.next) {
      const next = app.globalData.next
      app.globalData.next = null
      if (next.task) this.run(() => this.restore(next.task))
      else if (next.product)
        this.run(async () => {
          await this.workspace()
          this.setData({ category: '全部', query: '' })
          this.filter()
          if (this.bg) await this.select(next.product)
        })
      else this.start(next.room)
    } else if (this.data.active) this.poll(this.data.active)
  },
  onHide() {
    clearTimeout(this.timer)
    this.hidden = true
  },
  onUnload() {
    this.closed = true
    clearTimeout(this.timer)
    this.generation++
  },
  onResize() {
    if (this.bg)
      this.canvasSize()
        .then(() => this.rebind())
        .catch(() => this.start(this.data.room.id))
  },
  run(fn) {
    return ui.run(this, fn)
  },
  async start(id) {
    clearTimeout(this.timer)
    this.drag = null
    this.setData({ screen: 'loading', error: '', active: '', busy: true })
    try {
      const { user, users } = await api.session()
      this.setData({ user, users })
      if (!user) {
        this.setData({ screen: 'login' })
        return
      }
      await this.workspace()
      await new Promise((done) => this.setData({ screen: 'editor' }, done))
      await this.canvasSize()
      await this.open(id)
    } catch (e) {
      this.setData({ screen: 'error', error: e.message || '无法打开工作台' })
    } finally {
      if (!this.closed) this.setData({ busy: false })
    }
  },
  reload() {
    this.start(this.data.room && this.data.room.id)
  },
  login(e) {
    const values = e.detail.value
    this.run(async () => {
      await api.login(values)
      await this.start()
    })
  },
  account() {
    const users = this.data.users
    if (!users.length) {
      this.run(async () => {
        if (await ui.confirm('退出登录', '请先保存当前草稿。')) {
          await api.logout()
          wx.reLaunch({ url: '/pages/studio/index' })
        }
      })
      return
    }
    wx.showActionSheet({
      itemList: users.map(
        (u) => u.tenant + ' · ' + u.name + (u.manager ? '（主管）' : '（设计师）'),
      ),
      success: ({ tapIndex }) => {
        this.run(async () => {
          const next = users[tapIndex]
          if (!(await this.discard())) return
          const same = next.tenant === this.data.user.tenant
          await api.login(next)
          wx.reLaunch({
            url:
              '/pages/studio/index' + (same && this.data.room ? '?room=' + this.data.room.id : ''),
          })
        })
      },
    })
  },
  onLoad(options) {
    this.firstRoom = options.room
    this.generation = 0
  },
  async workspace() {
    const { products, rooms, engines } = await api.get('/workspace')
    this.items = products
    this.engines = engines
    this.setData({
      rooms: rooms.map((r) => ({ ...r, label: r.project + ' · ' + r.title })),
      categories: ['全部', ...new Set(products.map((p) => p.category))],
      engineLabels: engines.map((e) => ui.engine(e.id) + (e.cost ? ' · 预计 ¥' + e.cost : '')),
    })
    this.filter()
    const generation = ++this.generation
    // Limit concurrent connections on mobile networks.
    const queue = products.slice()
    const load = async () => {
      while (queue.length && generation === this.generation) {
        const item = queue.shift()
        try {
          item.path = await api.asset(item.image)
        } catch (_) {
          continue
        }
        if (generation === this.generation) this.filter()
      }
    }
    for (let i = 0; i < 3; i++) load()
  },
  filter() {
    const { category, query } = this.data
    const tiles = this.items.filter(
      (i) =>
        (category === '全部' || i.category === category) &&
        [i.title, i.code, i.spec].join(' ').toLowerCase().includes(query.trim().toLowerCase()),
    )
    this.setData({ tiles })
  },
  search(e) {
    this.setData({ query: e.detail.value })
    this.filter()
  },
  category(e) {
    this.setData({ category: e.currentTarget.dataset.name })
    this.filter()
  },
  canvasSize() {
    return new Promise((resolve, reject) => {
      wx.createSelectorQuery()
        .in(this)
        .select('#board')
        .fields({ node: true, size: true })
        .exec((res) => {
          const box = res[0]
          if (!box || !box.node || !box.width || !box.height)
            return reject(new Error('画布初始化失败，请升级微信后重试'))
          this.canvas = box.node
          this.cw = box.width
          this.ch = box.height
          const dpr = Math.min(3, wx.getWindowInfo().pixelRatio)
          this.canvas.width = this.cw * dpr
          this.canvas.height = this.ch * dpr
          this.ctx = this.canvas.getContext('2d')
          this.ctx.scale(dpr, dpr)
          resolve()
        })
    })
  },
  async image(id, layer) {
    const path = await (layer && (layer.yaw || layer.pitch) ? api.view(layer) : api.asset(id))
    return new Promise((resolve, reject) => {
      const im = this.canvas.createImage()
      const timer = setTimeout(() => reject(new Error('图片读取超时，请重试')), 15000)
      im.onload = () => {
        clearTimeout(timer)
        resolve(im)
      }
      im.onerror = () => {
        clearTimeout(timer)
        reject(new Error('图片解码失败，请重试'))
      }
      im.src = path
    })
  },
  async rebind() {
    this.bg = await this.image(this.data.room.photo)
    this.view = geo.fit(this.bg.width, this.bg.height, this.cw, this.ch)
    await this.applyScene(this.scene, true)
  },
  paint() {
    this.ctx.clearRect(0, 0, this.cw, this.ch)
    if (this.bg)
      geo.paint(
        this.ctx,
        this.view,
        this.bg,
        this.images,
        this.scene,
        this.data.mode,
        this.data.compare,
      )
  },
  async open(id) {
    const room =
      this.data.rooms.find((r) => r.id === (id || this.firstRoom)) || this.data.rooms[0] || null
    this.firstRoom = null
    this.bg = null
    this.images = new Map()
    this.scene = { layers: [], selected: 0, strokes: [] }
    this.p = null
    this.undo = []
    this.redo = []
    this.dirty = false
    this.setData({
      room,
      labels: [],
      selected: 0,
      roomIndex: Math.max(0, this.data.rooms.indexOf(room)),
      sku: null,
      mode: 'move',
      compare: false,
      engineIndex: 0,
      canUndo: false,
      canRedo: false,
    })
    this.paint()
    if (!room || !room.photo) return
    const [bg, history] = await Promise.all([this.image(room.photo), api.list(room.id)])
    this.bg = bg
    this.view = geo.fit(bg.width, bg.height, this.cw, this.ch)
    const saved = history.find((t) => t.id === room.draft)
    if (saved) await this.restore(saved)
    else if (this.items.length) await this.select(this.items[0].id, false)
    else this.paint()
    const active = history.find(ui.running)
    if (active) this.poll(active.id)
  },
  async restore(task) {
    if (task.photo !== this.data.room.photo) throw new Error('底图已切换，历史方案仅供查看')
    await this.applyScene(geo.readScene(task))
    this.undo = []
    this.redo = []
    this.dirty = false
    this.setData({
      engineIndex: Math.max(
        0,
        this.engines.findIndex((e) => e.id === task.provider),
      ),
      canUndo: false,
      canRedo: false,
      active: '',
    })
    clearTimeout(this.timer)
  },
  async applyScene(scene, reload = false) {
    const images = new Map()
    for (const layer of scene.layers) {
      const { skuId } = layer,
        key = geo.viewKey(layer)
      if (images.has(key)) continue
      const sku = this.items.find((i) => i.id === skuId)
      if (!sku) throw new Error('商品已不可用')
      const image = !reload && this.images.get(key)
      images.set(key, image || (await this.image(sku.image, layer)))
    }
    this.images = images
    this.scene = scene
    this.focusLayer(scene.selected)
  },
  focusLayer(index) {
    this.drag = null
    this.scene.selected = index
    this.p = this.scene.layers[index] || null
    const products = this.scene.layers.map((l) => this.items.find((i) => i.id === l.skuId))
    this.setData({
      sku: products[index] || null,
      yaw: (this.p && this.p.yaw) || 0,
      pitch: (this.p && this.p.pitch) || 0,
      labels: products.map((i, n) => n + 1 + ' · ' + i.title),
      selected: index,
      mode: 'move',
    })
    this.paint()
  },
  pickLayer(e) {
    if (this.data.busy || this.data.active) return
    this.focusLayer(Number(e.currentTarget.dataset.index))
  },
  async select(id, save = true) {
    if (!this.bg) throw new Error('请先选择房间并上传照片')
    const sku = this.items.find((i) => i.id === id)
    if (!sku) throw new Error('商品已不可用')
    const { layers } = this.scene
    if (layers.length >= 12) throw new Error('最多摆放 12 件，请先移除一件家具')
    const image = this.images.get(id) || (await this.image(sku.image))
    if (save) this.checkpoint()
    this.images.set(id, image)
    const layer = { ...geo.initial(sku.category, this.view, layers.length), skuId: id }
    if (sku.frames) layer.width = this.view.w * 0.32
    layers.push(layer)
    this.focusLayer(layers.length - 1)
  },
  choose(e) {
    if (this.data.active) return
    this.run(() => this.select(e.currentTarget.dataset.id))
  },
  snapshot() {
    return JSON.stringify(this.scene)
  },
  checkpoint() {
    this.undo.push(this.snapshot())
    if (this.undo.length > 30) this.undo.shift()
    this.redo = []
    this.dirty = true
    this.setData({ canUndo: true, canRedo: false })
  },
  step(e) {
    this.run(async () => {
      const back = e.currentTarget.dataset.type === 'undo'
      const [from, to] = back ? [this.undo, this.redo] : [this.redo, this.undo]
      if (!from.length) return
      const current = this.snapshot(),
        s = JSON.parse(from[from.length - 1])
      await this.applyScene(s)
      from.pop()
      to.push(current)
      this.setData({ canUndo: !!this.undo.length, canRedo: !!this.redo.length })
    })
  },
  tool(e) {
    if (!this.p || this.data.busy || this.data.active) return
    const op = e.currentTarget.dataset.op
    if (op === 'brush') {
      this.setData({ mode: this.data.mode === 'move' ? 'brush' : 'move' })
      this.paint()
      return
    }
    this.checkpoint()
    const { layers, selected } = this.scene
    if (op === 'remove') {
      const [removed] = layers.splice(selected, 1)
      const key = geo.viewKey(removed)
      if (!layers.some((l) => geo.viewKey(l) === key)) this.images.delete(key)
      return this.focusLayer(Math.max(0, Math.min(selected, layers.length - 1)))
    }
    if (op === 'front' || op === 'back') {
      const next = Math.max(0, Math.min(layers.length - 1, selected + (op === 'front' ? 1 : -1)))
      layers.splice(next, 0, layers.splice(selected, 1)[0])
      return this.focusLayer(next)
    }
    if (op === 'flip') this.p.flipX = !this.p.flipX
    if (op === 'rotate') this.p.rotation = (this.p.rotation + 15) % 360
    if (op === 'erase') this.scene.strokes = []
    if (op === 'larger' || op === 'smaller')
      this.p.width = Math.max(
        0.04 * this.view.w,
        Math.min(1.5 * this.view.w, this.p.width * (op === 'larger' ? 1.1 : 1 / 1.1)),
      )
    this.paint()
  },
  angle(e) {
    if (!this.p || this.data.active || this.drag || this.data.mode !== 'move') return
    const axis = e.currentTarget.dataset.axis
    return this.run(async () => {
      const next = { ...this.p }
      if (axis === 'reset') {
        next.yaw = 0
        next.pitch = 0
      } else if (axis === 'yaw' || axis === 'pitch') next[axis] = Number(e.detail.value)
      else return
      const key = geo.viewKey(next),
        previous = geo.viewKey(this.p)
      if (key === previous) return
      try {
        const image = this.images.get(key) || (await this.image(this.data.sku.image, next))
        if (this.closed) return
        this.checkpoint()
        this.scene.layers[this.scene.selected] = next
        this.images.set(key, image)
        if (!this.scene.layers.some((l) => geo.viewKey(l) === previous))
          this.images.delete(previous)
        this.focusLayer(this.scene.selected)
      } catch (error) {
        this.setData({ yaw: this.p.yaw || 0, pitch: this.p.pitch || 0 })
        throw error
      }
    })
  },
  brush(e) {
    this.setData({ brush: e.detail.value })
  },
  touches(e) {
    return Array.from(e.touches, (t) => geo.point(t, this.view))
  },
  begin(e) {
    if (!this.p || this.data.busy || this.data.compare || this.data.active) return
    const pts = this.touches(e)
    if (this.data.mode === 'brush') {
      if (pts.length !== 1) return
      if (
        this.scene.strokes.length >= 100 ||
        this.scene.strokes.reduce((n, s) => n + s.points.length, 0) >= 12000
      )
        return ui.notice('笔画已满，请先清除部分蒙版')
      this.checkpoint()
      this.scene.strokes.push({
        size: Math.max(1, (this.view.w * this.data.brush) / 100),
        points: [pts[0]],
      })
      this.paint()
    } else if (!this.drag) {
      const index =
        pts.length === 1 ? geo.hit(pts[0], this.scene, this.images) : this.scene.selected
      if (index < 0) return
      if (index !== this.scene.selected) this.focusLayer(index)
      this.checkpoint()
    }
    this.drag = { pts, p: this.p }
  },
  move(e) {
    if (!this.drag || !this.p || this.data.busy) return
    const pts = this.touches(e)
    if (!pts.length) return
    if (this.data.mode === 'brush') {
      const strokes = this.scene.strokes,
        points = strokes[strokes.length - 1].points
      if (pts.length !== 1 || geo.dist(points[points.length - 1], pts[0]) < 1 / this.view.k) return
      if (strokes.reduce((n, s) => n + s.points.length, 0) >= 12000) {
        this.drag = null
        ui.notice('笔画已满')
        return
      }
      points.push(pts[0])
    } else if (pts.length !== this.drag.pts.length) this.drag = { pts, p: this.p }
    else {
      this.p = geo.transform(this.drag.pts, pts, this.drag.p, this.view)
      this.scene.layers[this.scene.selected] = this.p
    }
    this.paint()
  },
  end(e) {
    this.drag =
      this.drag && e.touches.length && this.data.mode === 'move'
        ? { pts: this.touches(e), p: this.p }
        : null
  },
  compare(e) {
    this.setData({ compare: e.type === 'touchstart' })
    this.paint()
  },
  discard() {
    return !this.dirty || ui.confirm('离开当前方案', '尚有未保存的调整，确定放弃吗？', '放弃调整')
  },
  switchRoom(e) {
    this.run(async () => {
      if (await this.discard()) await this.start(this.data.rooms[Number(e.detail.value)].id)
    })
  },
  manage(e) {
    const type = e.currentTarget.dataset.type
    this.run(async () => {
      if (type === 'product' || (await this.discard()))
        wx.navigateTo({ url: '/pages/manage/index?type=' + type })
    })
  },
  photo() {
    this.run(async () => {
      const room = this.data.room
      if (
        room.photo &&
        !(await ui.confirm('更换房间图', '这会重置当前草稿和采用标记，历史版本仍可查看。', '更换'))
      )
        return
      const file = await ui.pick(true)
      await api.upload('/rooms/' + room.id + '/photo', file)
      await this.start(room.id)
    })
  },
  engine(e) {
    this.setData({ engineIndex: Number(e.detail.value) })
  },
  records(e) {
    const id = e.currentTarget.dataset.id || ''
    if (id) {
      clearTimeout(this.timer)
      this.setData({ active: '' })
    }
    wx.navigateTo({ url: '/pages/records/index?room=' + this.data.room.id + '&id=' + id })
  },
  submit(e) {
    this.run(async () => {
      const draft = e.currentTarget.dataset.type === 'draft'
      const { room, sku, engineIndex } = this.data
      const provider = this.engines[engineIndex].id
      if (!this.p || !sku) return
      if (!draft) {
        if (this.data.active) return
        if (provider === 'local' && this.scene.strokes.length)
          throw new Error('本地合成不支持修复。请清空蒙版或选择已配置的 AI 引擎。')
        if (provider !== 'local') {
          if (!this.scene.strokes.length) throw new Error('请先涂抹要修复的旧家具区域')
          if (
            !(await ui.confirm(
              '确认 AI 修复',
              '将向 ' + ui.engine(provider) + ' 发送房间图和蒙版，可能产生费用。请确认已获授权。',
              '确认生成',
            ))
          )
            return
        }
      }
      const task = await api.post(api.renders + (draft ? '/draft' : ''), {
        projectId: room.project_id,
        roomId: room.id,
        roomImageId: room.photo,
        skuId: sku.id,
        provider,
        placement: this.scene,
        requestKey: api.requestKey(),
      })
      this.dirty = false
      this.setData({ 'room.draft': task.id, mode: 'move' })
      this.paint()
      if (draft) ui.notice('草稿已保存，可在网页端继续')
      else this.poll(task.id)
    })
  },
  poll(id) {
    clearTimeout(this.timer)
    this.setData({ active: id })
    const roomId = this.data.room.id
    const tick = async () => {
      if (this.closed || this.hidden || this.data.active !== id) return
      try {
        const task = await api.get(api.renders + '/' + id)
        if (this.closed || this.hidden || this.data.active !== id || this.data.room.id !== roomId)
          return
        if (ui.running(task)) this.timer = setTimeout(tick, 1600)
        else {
          this.setData({ active: '' })
          wx.navigateTo({ url: '/pages/records/index?room=' + roomId + '&id=' + id })
        }
      } catch (e) {
        this.setData({ active: '' })
        ui.notice('请在方案记录中检查任务状态')
      }
    }
    this.timer = setTimeout(tick, 1200)
  },
})
