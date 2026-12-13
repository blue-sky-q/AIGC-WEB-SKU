const { origin } = require('../config')
const root = origin.replace(/\/$/, '') + '/api/v1'
const renders = '/ai-renders'
let cookie = ''
let epoch = 0
const files = new Map()

// Session data stays in memory. Never put credentials on asset URLs.
function clear() {
  epoch++
  cookie = ''
  files.clear()
}
function readCookie(res) {
  const headers = res.header || {}
  const key = Object.keys(headers).find((k) => k.toLowerCase() === 'set-cookie')
  const all = [].concat(res.cookies || [], headers[key] || []).join(', ')
  const match = all.match(/(?:^|[,;]\s*)(JSESSIONID|HFP_PREVIEW)=([^;,\s]+)/i)
  if (match) {
    const next = match[1] + '=' + match[2]
    if (cookie && next !== cookie) clear()
    cookie = next
  }
}
function send(path, method, data, filePath, download) {
  const generation = epoch
  if (!/^https:\/\//.test(root) && !/^http:\/\/(localhost|127\.0\.0\.1)(:\d+)?\//.test(root)) {
    return Promise.reject(new Error('请在 config.js 中配置 HTTPS 服务地址'))
  }
  return new Promise((resolve, reject) => {
    const header = { 'X-Studio': 'studio' }
    if (cookie) header.Cookie = cookie
    const options = {
      url: root + path,
      header,
      timeout: filePath || download ? 60000 : 20000,
      fail() {
        const uncertain = method === 'POST' && path.startsWith(renders)
        reject(
          new Error(
            uncertain
              ? '请求中断，请先在方案记录中核对结果，避免重复提交'
              : '无法连接服务，请检查网络、后端地址和微信合法域名配置',
          ),
        )
      },
      success(res) {
        if (generation !== epoch) return reject(new Error('账号已切换，请重新打开'))
        if (path === '/session') readCookie(res)
        let value = res.data
        if (typeof value === 'string' && /^\s*[\[{]/.test(value)) {
          try {
            value = JSON.parse(value)
          } catch (_) {
            return reject(new Error('服务器返回了无效数据'))
          }
        }
        if (res.statusCode === 401 && path !== '/session') {
          clear()
          const err = new Error('会话已过期，请重新进入工作台')
          err.expired = true
          return reject(err)
        }
        if (res.statusCode < 200 || res.statusCode >= 300) {
          return reject(
            new Error(
              (value && value.message) ||
                (res.statusCode === 413 ? '图片太大' : '请求失败（' + res.statusCode + '）'),
            ),
          )
        }
        if (typeof value === 'string' && /^\s*</.test(value))
          return reject(new Error('请配置直连后端，不能使用网页登录地址'))
        resolve(download ? res.tempFilePath : value)
      },
    }
    if (download) return wx.downloadFile(options)
    if (filePath) return wx.uploadFile({ ...options, filePath, name: 'file', formData: data || {} })
    if (data) header['content-type'] = 'application/json'
    wx.request({ ...options, method, data, dataType: 'text' })
  })
}
const get = (path) => send(path, 'GET')
const post = (path, data) => send(path, 'POST', data || {})
const upload = (path, file, data) => send(path, 'POST', data, file)
async function session() {
  const result = await get('/session')
  if (!result || !Array.isArray(result.users)) throw new Error('请检查后端地址和版本')
  if (result.user && !cookie) throw new Error('未获取到会话，请检查服务端 Cookie 配置')
  return result
}
async function login(user) {
  const result = await post('/session', user)
  epoch++
  files.clear()
  if (!cookie) throw new Error('登录会话不可用')
  return result
}
async function logout() {
  try {
    await send('/session', 'DELETE')
  } finally {
    clear()
  }
}
function view(layer) {
  const path =
    '/products/' +
    encodeURIComponent(layer.skuId) +
    '/view?yaw=' +
    (layer.yaw || 0) +
    '&pitch=' +
    (layer.pitch || 0)
  return send(path, 'GET', null, null, true)
}
function asset(id) {
  if (!id) return Promise.reject(new Error('图片不存在'))
  if (!files.has(id)) {
    const request = send('/assets/' + encodeURIComponent(id), 'GET', null, null, true)
    files.set(id, request)
    request.catch(() => {
      if (files.get(id) === request) files.delete(id)
    })
  }
  return files.get(id)
}
function requestKey() {
  return (
    'mp-' +
    Date.now().toString(36) +
    '-' +
    Math.random().toString(36).slice(2) +
    '-' +
    Math.random().toString(36).slice(2)
  )
}
const list = (roomId) => get(renders + '?roomId=' + encodeURIComponent(roomId))
module.exports = {
  get,
  post,
  upload,
  session,
  login,
  logout,
  asset,
  view,
  list,
  renders,
  requestKey,
}
