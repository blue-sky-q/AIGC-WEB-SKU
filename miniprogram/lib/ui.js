function notice(title) {
  wx.showToast({ title, icon: 'none', duration: 2200 })
}
function confirm(title, content, confirmText = '确定') {
  return new Promise((resolve) =>
    wx.showModal({
      title,
      content,
      confirmText,
      confirmColor: '#3168f6',
      success: (r) => resolve(r.confirm),
      fail: () => resolve(false),
    }),
  )
}
function native(name, options = {}) {
  return new Promise((resolve, reject) =>
    wx[name]({
      ...options,
      success: resolve,
      fail(err) {
        const msg = err.errMsg || ''
        reject(
          Object.assign(
            new Error(
              msg.includes('auth deny') ? '请在小程序设置中允许相应权限' : '操作未完成，请重试',
            ),
            { cancel: msg.includes('cancel') },
          ),
        )
      },
    }),
  )
}
async function run(page, fn) {
  if (page.data.busy || page.closed) return
  page.setData({ busy: true })
  try {
    await fn()
  } catch (e) {
    if (page.closed || e.cancel) return
    if (e.expired) {
      if (await confirm('会话失效', e.message, '重新进入')) wx.reLaunch({ url: '/pages/studio/index' })
    } else wx.showModal({ title: '操作未完成', content: e.message || '请稍后重试', showCancel: false })
  } finally {
    if (!page.closed) page.setData({ busy: false })
  }
}
async function pick(room) {
  const res = await native('chooseMedia', {
    count: 1,
    mediaType: ['image'],
    sourceType: room ? ['album', 'camera'] : ['album'],
    sizeType: ['original'],
  })
  const file = res.tempFiles[0]
  if (!room) {
    if (file.size > 12 * 1024 * 1024) throw new Error('商品图不能超过 12 MB')
    return file.tempFilePath
  }
  if (file.size > 25 * 1024 * 1024) throw new Error('房间照片不能超过 25 MB')
  const src = file.tempFilePath
  const { width, height, type } = await native('getImageInfo', { src })
  if (type === 'png' && Math.max(width, height) <= 1536 && file.size <= 12 * 1024 * 1024) return src
  const ratio = Math.min(1, 1536 / Math.max(width, height))
  const out = await native('compressImage', {
    src,
    quality: 92,
    compressedWidth: Math.round(width * ratio),
    compressedHeight: Math.round(height * ratio),
  })
  const info = await native('getImageInfo', { src: out.tempFilePath })
  if (Math.max(info.width, info.height) > 1536)
    throw new Error('请使用长边不超过 1536 像素的照片或升级微信后重试')
  return out.tempFilePath
}
const statuses = {
  DRAFT: '草稿',
  QUEUED: '排队中',
  PROCESSING: '生成中',
  SUCCEEDED: '已生成',
  PENDING: '待审核',
  APPROVED: '已通过',
  REJECTED: '已退回',
  FAILED: '生成失败',
  UNKNOWN: '待核账',
}
const running = (t) => t.status === 'QUEUED' || t.status === 'PROCESSING'
const engine = (id) => ({ local: '本地合成', openai: 'OpenAI', seedream: 'Seedream' })[id] || id
function returnToStudio(next) {
  getApp().globalData.next = next
  wx.navigateBack()
}
module.exports = { notice, confirm, native, run, pick, statuses, running, engine, returnToStudio }
