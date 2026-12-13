const { readScene } = require('../../lib/placement')
const api = require('../../lib/api')
const ui = require('../../lib/ui')
function time(ms) {
  const d = new Date(ms)
  const pad = (n) => ('0' + n).slice(-2)
  return (
    d.getFullYear() +
    '.' +
    pad(d.getMonth() + 1) +
    '.' +
    pad(d.getDate()) +
    ' ' +
    pad(d.getHours()) +
    ':' +
    pad(d.getMinutes())
  )
}
Page({
  data: {
    busy: false,
    onlyPending: false,
    records: [],
    task: null,
    note: '',
    original: false,
    error: '',
    loading: true,
  },
  onLoad({ room, id }) {
    this.roomId = room
    this.selected = id
  },
  onShow() {
    this.hidden = false
    this.refresh(this.selected)
  },
  onHide() {
    this.hidden = true
    clearTimeout(this.timer)
  },
  onUnload() {
    this.closed = true
    clearTimeout(this.timer)
    this.revision++
  },
  onPullDownRefresh() {
    this.refresh(this.selected).finally(() => wx.stopPullDownRefresh())
  },
  reload() {
    this.refresh(this.selected)
  },
  async refresh(id) {
    clearTimeout(this.timer)
    this.selected = id
    const n = (this.revision = (this.revision || 0) + 1)
    this.setData({ error: '', loading: true })
    try {
      const { user } = await api.session()
      if (!user) throw new Error('请返回工作台重新登录')
      const { rooms, products } = await api.get('/workspace')
      const room = rooms.find((r) => r.id === this.roomId)
      if (!room) throw new Error('房间不存在或无权访问')
      const raw = await api.list(room.id)
      const records = raw.map((t) => {
        const names = readScene(t).layers.map((l) => {
          const p = products.find((i) => i.id === l.skuId)
          return p ? p.title + ' · ' + p.code : '商品不可用'
        })
        const { placement_json, ...rest } = t
        return {
          ...rest,
          title: (names.length > 1 ? names.length + ' 件 · ' : '') + names.join('、'),
          date: time(t.created_at),
          label: room.adopted === t.id ? '已采用' : ui.statuses[t.status],
          source: ui.engine(t.provider),
          running: ui.running(t),
        }
      })
      this.raw = raw
      const task = records.find((t) => t.id === id) || null
      const before = task ? await api.asset(task.photo) : ''
      const after = task && task.output_asset ? await api.asset(task.output_asset) : ''
      const sku = task && products.find((p) => p.id === task.sku_id)
      const reference = sku ? await api.asset(sku.image) : ''
      if (n !== this.revision || this.closed) return
      this.setData({
        user,
        room,
        records,
        task,
        before,
        after,
        reference,
        original: false,
        loading: false,
        pending: records.filter((t) => t.status === 'PENDING').length,
        review:
          !!task && task.status === 'PENDING' && user.manager && user.name !== task.created_by,
        canEdit: !!task && room.photo === task.photo && !task.running,
        active: records.some((t) => t.running),
      })
      const active = task ? task.running : records.some((t) => t.running)
      if (active && !this.hidden)
        this.timer = setTimeout(() => this.check(id || records.find((t) => t.running).id, n), 1600)
    } catch (e) {
      if (n === this.revision && !this.closed)
        this.setData({ error: e.message || '无法载入方案', loading: false })
    }
  },
  async check(id, n) {
    try {
      const t = await api.get(api.renders + '/' + id)
      if (this.hidden || this.closed || n !== this.revision) return
      if (ui.running(t)) this.timer = setTimeout(() => this.check(id, n), 1800)
      else this.refresh(this.selected)
    } catch (e) {
      if (!this.closed && n === this.revision) this.setData({ error: e.message })
    }
  },
  show(e) {
    this.setData({ note: '' })
    this.refresh(e.currentTarget.dataset.id || '')
  },
  filter() {
    this.setData({ onlyPending: !this.data.onlyPending })
  },
  compare(e) {
    this.setData({ original: e.type === 'touchstart' })
  },
  preview() {
    const { before, after } = this.data
    wx.previewImage({ current: after || before, urls: after ? [before, after] : [before] })
  },
  save() {
    ui.run(this, async () => {
      await ui.native('saveImageToPhotosAlbum', { filePath: this.data.after })
      ui.notice('已保存到相册')
    })
  },
  edit() {
    ui.run(this, async () => {
      if (await ui.confirm('继续编辑', '将用此版本替换工作台当前未保存的调整。', '继续'))
        ui.returnToStudio({ task: this.raw.find((t) => t.id === this.selected) })
    })
  },
  retry() {
    ui.run(this, async () => {
      const t = this.data.task
      if (
        t.provider !== 'local' &&
        !(await ui.confirm(
          '重新生成',
          '会再次向 ' + t.source + ' 提交房间图、蒙版，可能产生新的费用。请确认已获授权。',
          '重新生成',
        ))
      )
        return
      const next = await api.post(api.renders + '/' + t.id + '/retry', {
        requestKey: api.requestKey(),
      })
      await this.refresh(next.id)
    })
  },
  note(e) {
    this.setData({ note: e.detail.value })
  },
  decide(e) {
    const action = e.currentTarget.dataset.action
    ui.run(this, async () => {
      const t = this.data.task
      if (action === 'reject' && !this.data.note.trim()) throw new Error('请填写退回原因')
      if (
        action === 'approve' &&
        !(await ui.confirm('通过并采用', '设为该房间当前采用的方案？', '确认采用'))
      )
        return
      const path = api.renders + '/' + t.id
      if (action === 'submit') await api.post(path + '/confirm')
      else await api.post(path + '/review', { approve: action === 'approve', note: this.data.note })
      await this.refresh(t.id)
    })
  },
})
