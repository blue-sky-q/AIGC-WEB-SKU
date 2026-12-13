const api = require('../../lib/api')
const ui = require('../../lib/ui')
Page({
  data: { busy: false, projects: [{ id: '', label: '新建房源与项目' }], index: 0, file: '' },
  onLoad({ type }) {
    this.setData({ product: type === 'product' })
    wx.setNavigationBarTitle({ title: this.data.product ? '录入家具' : '新增房间' })
    if (!this.data.product)
      ui.run(this, async () => {
        const { rooms } = await api.get('/workspace')
        const projects = this.data.projects.slice()
        for (const r of rooms)
          if (!projects.some((p) => p.id === r.project_id))
            projects.push({ id: r.project_id, label: r.project + ' · ' + r.building })
        this.setData({ projects })
      })
  },
  onUnload() {
    this.closed = true
  },
  select(e) {
    this.setData({ index: Number(e.detail.value) })
  },
  format(e) {
    this.setData({ turntable: e.detail.value })
  },
  pick() {
    ui.run(this, async () => this.setData({ file: await ui.pick(false) }))
  },
  save(e) {
    const fields = e.detail.value
    ui.run(this, async () => {
      for (const k of Object.keys(fields)) {
        if (k === 'cutout' || k === 'turntable') continue
        fields[k] = fields[k].trim()
        if (!fields[k]) throw new Error('请填写完整信息')
      }
      if (this.data.product) {
        if (!this.data.file) throw new Error('请选择商品图')
        fields.cutout = String(!fields.turntable && !!fields.cutout)
        fields.turntable = String(!!fields.turntable)
        const product = await api.upload('/products', this.data.file, fields)
        ui.returnToStudio({ product })
      } else {
        fields.projectId = this.data.projects[this.data.index].id
        const room = await api.post('/rooms', fields)
        ui.returnToStudio({ room })
      }
    })
  },
})
