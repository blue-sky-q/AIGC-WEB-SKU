const { test } = require('node:test')
const assert = require('node:assert/strict')
const path = require('node:path')
const fs = require('node:fs')
const { wxmlToJs, wxssToJs } = require('miniprogram-compiler')
const geo = require('../../miniprogram/lib/placement')
const root = path.resolve(__dirname, '../../miniprogram')
test('WXML and WXSS compile, page bindings resolve', () => {
  const styles = wxssToJs(root)
  assert.match(styles, /3168f6/i)
  new Function('global', styles)
  const render = new Function('global', 'window', wxmlToJs(root))({}, {})
  const pages = require('../../miniprogram/app.json').pages
  for (const page of pages) {
    let logic
    global.Page = (def) => (logic = def)
    require(path.join(root, page + '.js'))
    const source = fs.readFileSync(path.join(root, page + '.wxml'), 'utf8')
    for (const [, handler] of source.matchAll(/(?:bind|catch)\w+="(\w+)"/g))
      assert.equal(typeof logic[handler], 'function', page + ': ' + handler)
    const generate = render('./' + page + '.wxml') || render(page + '.wxml')
    const tree = generate({
      ...logic.data,
      screen: 'editor',
      user: { name: '林悦' },
      room: { title: '客厅' },
      sku: null,
    })
    assert.equal(tree.tag, 'wx-page')
    assert.ok(tree.children.length)
  }
})
test('letterboxing, two-finger rotation, size and position limits', () => {
  const v = geo.fit(1200, 600, 360, 240)
  assert.deepEqual(geo.point({ x: 180, y: 120 }, v), { x: 600, y: 300 })
  assert.deepEqual(geo.point({ x: 400, y: 0 }, v), { x: 1200, y: 0 })
  const p = geo.initial('沙发', v)
  const start = [
    { x: 200, y: 300 },
    { x: 400, y: 300 },
  ]
  const t = geo.transform(
    start,
    [
      { x: 300, y: 100 },
      { x: 300, y: 500 },
    ],
    p,
    v,
  )
  assert.equal(t.rotation, 90)
  assert.equal(t.width, p.width * 2)
  assert.equal(t.x, p.x)
  assert.equal(t.y, p.y)
  assert.equal(
    geo.transform(
      start,
      [
        { x: 0, y: 0 },
        { x: 0, y: 0 },
      ],
      p,
      v,
    ).width,
    48,
  )
  assert.equal(geo.transform([start[0]], [{ x: 1200, y: 600 }], p, v).x, 1200)
})
test('session changes clear the asset cache and a 401 never replays the request', async () => {
  const api = require('../../miniprogram/lib/api')
  const cookies = []
  let calls = 0
  global.wx = {
    request(opts) {
      calls++
      if (opts.url.endsWith('/session')) {
        const token = opts.method === 'POST' ? 'second' : 'first'
        return opts.success({
          statusCode: 200,
          header: { 'Set-Cookie': 'HFP_PREVIEW=' + token + '; Secure; HttpOnly' },
          data: { user: { name: 'test' }, users: [] },
        })
      }
      opts.success({ statusCode: 401, data: { message: 'expired' } })
    },
    downloadFile(opts) {
      cookies.push(opts.header.Cookie)
      opts.success({ statusCode: 200, tempFilePath: 'temp' })
    },
  }
  await api.session()
  await api.asset('item')
  await api.asset('item')
  await api.login({ name: 'test' })
  await api.asset('item')
  assert.deepEqual(cookies, ['HFP_PREVIEW=first', 'HFP_PREVIEW=second'])
  await assert.rejects(api.get('/workspace'), (e) => e.expired === true)
  assert.equal(calls, 3)
})

test('legacy drafts and rotated selection preserve the room mask and layer order', () => {
  const placement = {
    x: 80,
    y: 60,
    width: 100,
    rotation: 90,
    flipX: true,
    strokes: [{ size: 5, points: [{ x: 11, y: 22 }] }],
  }
  const scene = geo.readScene({
    sku_id: 'chair',
    sku_version: 3,
    placement_json: JSON.stringify(placement),
  })
  assert.deepEqual(scene.strokes, placement.strokes)
  assert.equal(scene.layers[0].skuVersion, 3)
  const images = new Map([['chair', { width: 100, height: 50 }]])
  scene.layers.push({ ...scene.layers[0], x: 120 })
  assert.equal(geo.hit({ x: 80, y: 100 }, scene, images), 0)
  assert.equal(geo.hit({ x: 120, y: 60 }, scene, images), 1)
  assert.equal(geo.hit({ x: 40, y: 60 }, scene, images), -1)
})
