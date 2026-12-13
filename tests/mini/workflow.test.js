// Execute the native page controllers with a minimal wx adapter against an isolated Spring server.
const { test } = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const { spawn } = require('node:child_process')
const { setTimeout: wait } = require('node:timers/promises')
const { createCanvas, Image } = require('@napi-rs/canvas')
const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'hfp-mini-'))
const repo = path.resolve(__dirname, '../..')
let serial = 0,
  redirect = '',
  errors = []
const app = { globalData: {} }
global.getApp = () => app
const board = createCanvas(390, 260)
board.createImage = () => new Image()
function page(name) {
  let def
  global.Page = (opts) => {
    def = opts
  }
  const file = require.resolve('../../miniprogram/pages/' + name + '/index')
  delete require.cache[file]
  require(file)
  return {
    ...def,
    setData(patch, done) {
      for (const [key, value] of Object.entries(patch)) {
        const names = key.split('.')
        const prop = names.pop()
        names.reduce((item, k) => item[k], this.data)[prop] = value
      }
      if (done) done()
    },
  }
}
const event = (dataset = {}) => ({ currentTarget: { dataset } })
async function until(check, attempts = 180) {
  for (let n = 0; n < attempts; n++) {
    if (errors.length) throw Error(errors.join('; '))
    if (check()) return
    await wait(100)
  }
  throw Error('Timed out')
}
async function request(opts) {
  const headers = opts.header
  let body
  if (opts.filePath) {
    body = new FormData()
    body.append('file', new Blob([fs.readFileSync(opts.filePath)]), path.basename(opts.filePath))
    for (const [k, v] of Object.entries(opts.formData)) body.append(k, v)
  } else if (opts.data) body = JSON.stringify(opts.data)
  const res = await fetch(opts.url, {
    method: opts.method || (opts.filePath ? 'POST' : 'GET'),
    headers,
    body,
  })
  const info = {
    statusCode: res.status,
    header: Object.fromEntries(res.headers),
    cookies: res.headers.getSetCookie(),
  }
  if (opts.download && res.ok) {
    info.tempFilePath = path.join(temp, String(++serial) + '.png')
    fs.writeFileSync(info.tempFilePath, Buffer.from(await res.arrayBuffer()))
  } else info.data = await res.text()
  opts.success(info)
}
global.wx = {
  request,
  uploadFile: request,
  downloadFile: (opts) => request({ ...opts, download: true }),
  createSelectorQuery: () => ({
    in() {
      return this
    },
    select() {
      return this
    },
    fields() {
      return this
    },
    exec(cb) {
      cb([{ node: board, width: 390, height: 260 }])
    },
  }),
  getWindowInfo: () => ({ pixelRatio: 2 }),
  showToast() {},
  showModal(opts) {
    if (opts.showCancel === false) errors.push(opts.content)
    else opts.success({ confirm: true })
  },
  navigateTo(opts) {
    redirect = opts.url
  },
  navigateBack() {},
  setNavigationBarTitle() {},
}
test(
  'native editor to Spring: session, upload, draft, render, compare, reviewer, isolation',
  { timeout: 85000 },
  async (t) => {
    const jar = path.join(repo, 'target/studio-1.2.0-SNAPSHOT.jar')
    assert.ok(fs.existsSync(jar), 'Build the backend with mvn package first')
    const server = spawn(
      'java',
      [
        '-jar',
        jar,
        '--server.port=0',
        '--server.address=127.0.0.1',
        '--studio.demo=true',
        '--spring.datasource.url=jdbc:h2:mem:mp;MODE=MySQL;DATABASE_TO_LOWER=TRUE',
        '--spring.datasource.username=sa',
        '--spring.datasource.password=',
      ],
      { cwd: temp },
    )
    t.after(() => {
      server.kill()
      fs.rmSync(temp, { recursive: true, force: true })
    })
    let logs = ''
    server.stdout.on('data', (b) => {
      logs += b.toString()
    })
    server.stderr.on('data', (b) => {
      logs += b.toString()
    })
    await until(() => logs.includes('Started Studio') || server.exitCode !== null, 450)
    const port = logs.match(/Tomcat started on port (\d+)/)
    assert.ok(port, logs.slice(-1000))
    require('../../miniprogram/config').origin = 'http://127.0.0.1:' + port[1]
    const api = require('../../miniprogram/lib/api')
    const studio = page('studio')
    studio.onLoad({})
    await studio.start()
    assert.equal(studio.data.screen, 'editor', studio.data.error)
    assert.ok(studio.data.sku)
    const room = studio.data.room
    const sample = path.join(repo, 'src/main/resources/demo')
    const manage = page('manage')
    manage.setData({ product: true, file: path.join(sample, '1.png') })
    manage.save({
      detail: {
        value: { code: 'MP-1', title: '测试沙发', category: '沙发', spec: '棕色', cutout: false },
      },
    })
    await until(() => !manage.data.busy)
    const product = app.globalData.next.product
    assert.ok(product)
    const roomId = await api.post('/rooms', { projectId: room.project_id, room: '主卧' })
    await api.upload('/rooms/' + roomId + '/photo', path.join(sample, 'room.jpg'))
    await studio.start(roomId)
    await studio.select(product)
    assert.equal(studio.scene.layers.length, 2)
    const original = { ...studio.scene.layers[0] }
    const old = studio.p.x
    studio.begin({ touches: [{ x: 94, y: 182 }] })
    studio.move({ touches: [{ x: 64, y: 182 }] })
    studio.end({ touches: [] })
    assert.ok(studio.p.x < old)
    assert.deepEqual(studio.scene.layers[0], original)
    await studio.select(product)
    assert.equal(studio.scene.layers.length, 3)
    studio.tool(event({ op: 'back' }))
    assert.equal(studio.scene.selected, 1)
    assert.ok(studio.scene.layers[2].x < old && studio.scene.layers[1].x > old)
    studio.tool(event({ op: 'remove' }))
    assert.equal(studio.scene.layers.length, 2)
    studio.step(event({ type: 'undo' }))
    await until(() => !studio.data.busy)
    assert.equal(studio.scene.layers.length, 3)
    studio.pickLayer(event({ index: 2 }))
    const setAngle = (axis, value) => studio.angle({ ...event({ axis }), detail: { value } })
    await setAngle('yaw', 25)
    assert.equal(studio.scene.layers[1].yaw, 0)
    assert.equal(studio.scene.layers[2].yaw, 25)
    const chair = studio.items.find((i) => i.code === 'CHR-360')
    assert.equal(chair.frames, 72)
    await studio.select(chair.id)
    await setAngle('yaw', 90)
    await setAngle('pitch', 12)
    await studio.select(chair.id)
    await setAngle('yaw', -135)
    assert.equal(studio.scene.layers[3].yaw, 90)
    assert.equal(studio.scene.layers[4].yaw, -135)
    assert.ok(studio.images.has(chair.id + ':90:12'))
    assert.ok(studio.images.has(chair.id + ':-135:0'))
    studio.pickLayer(event({ index: 2 }))
    studio.tool(event({ op: 'flip' }))
    studio.tool(event({ op: 'brush' }))
    studio.begin({ touches: [{ x: 100, y: 130 }] })
    studio.move({ touches: [{ x: 120, y: 130 }] })
    studio.end({ touches: [] })
    assert.equal(studio.scene.strokes[0].points.length, 2)
    studio.tool(event({ op: 'erase' }))
    studio.submit(event({ type: 'draft' }))
    await until(() => !studio.data.busy)
    const draft = (await api.list(roomId))[0]
    const saved = JSON.parse(draft.placement_json)
    assert.equal(saved.layers.length, 5)
    assert.deepEqual(
      saved.layers.map(({ skuVersion, ...layer }) => layer),
      studio.scene.layers,
    )
    assert.ok(saved.layers.every((l) => l.skuVersion === 1))
    assert.deepEqual(saved.strokes, studio.scene.strokes)
    await studio.start(roomId)
    assert.deepEqual(studio.scene, saved)
    assert.equal(studio.p.flipX, true)
    assert.equal(studio.scene.layers[1].flipX, false)
    if (process.env.TEST_MOBILE_WEB === '1') {
      const web = require('node:child_process').spawnSync(
        'python',
        ['tests/mobile_roundtrip.py', port[1], roomId],
        { cwd: repo, encoding: 'utf8', timeout: 40000 },
      )
      assert.equal(web.status, 0, web.stderr)
      await studio.start(roomId)
      saved.selected = 0
      saved.layers[0].rotation = 15
      saved.layers[0].pitch = 8
      assert.deepEqual(studio.scene, saved)
    }
    studio.submit(event())
    await until(() => redirect.includes('/pages/records'))
    const taskId = redirect.split('&id=')[1]
    const records = page('records')
    records.onLoad({ room: roomId, id: taskId })
    await records.refresh(taskId)
    assert.equal(records.data.task.status, 'SUCCEEDED', records.data.error)
    assert.notEqual(records.data.before, records.data.after)
    assert.ok(fs.statSync(records.data.after).size > 20000)
    records.decide(event({ action: 'submit' }))
    await until(() => !records.data.busy)
    assert.equal(records.data.task.status, 'PENDING')
    await api.login(studio.data.users[1])
    await records.refresh(taskId)
    assert.ok(records.data.review)
    records.decide(event({ action: 'approve' }))
    await until(() => !records.data.busy)
    assert.equal(records.data.room.adopted, taskId)
    await api.login(studio.data.users[2])
    await api.get('/workspace')
    await assert.rejects(api.asset(draft.photo))
    await assert.rejects(api.get(api.renders + '/' + taskId))
    assert.deepEqual(errors, [])
    studio.onUnload()
    records.onUnload()
  },
)
