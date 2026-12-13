from playwright.sync_api import sync_playwright
import sys
with sync_playwright() as pw:
 b=pw.chromium.launch(executable_path='/usr/bin/chromium',args=['--no-sandbox'])
 page=b.new_page(viewport={'width':1366,'height':870})
 page.set_default_timeout(12000)
 page.on("pageerror",lambda e: print("ERROR",e))
 page.on("response",lambda r: print("bad",r.status,r.url,r.text()[:200]) if r.status>=400 else None)
 page.goto('http://127.0.0.1:'+sys.argv[1])
 l=page.locator
 def click(t):page.get_by_text(t,exact=True).first.click()
 def drag(s,x,y):
  pos=l(s).first.bounding_box()
  a,b=pos['x']+pos['width']/2,pos['y']+pos['height']/2
  page.mouse.move(a,b);page.mouse.down()
  page.mouse.move(a+x,b+y,steps=10);page.mouse.up()
  page.wait_for_timeout(80)
 try:
  l('.selection').wait_for()
  layers=l('.layers button')
  assert layers.count()==1
  click('森野休闲椅')
  assert layers.count()==2
  click('森野休闲椅')
  assert layers.count()==3
  l('[title=后移一层]').click()
  assert layers.nth(1).get_attribute('aria-pressed')=='true'
  l('[title=移除家具]').click()
  assert layers.count()==2
  l('[title=撤销]').click()
  assert layers.count()==3
  l('[title=重做]').click()
  assert layers.count()==2
  layers.first.click()
  assert '沙发' in l('.chosen').inner_text()
  layers.last.click()
  l('.selection').wait_for()
  old=l('.selection').bounding_box()
  drag('.selection',-36,5)
  print('move',old,l('.selection').bounding_box())
  assert abs(l('.selection').bounding_box()['x']-old['x']+36)<2
  drag('.corner',-35,-25)
  print('scale',l('.selection').bounding_box())
  assert l('.selection').bounding_box()['width']>old['width']
  click('翻转'); click('旋转')
  l('[title=撤销]').click()
  click('保存草稿')
  page.get_by_text('草稿已保存到当前房间').wait_for()
  page.reload()
  l('.selection').wait_for()
  assert '森野' in l('.chosen').inner_text()
  assert layers.count()==2
  assert '沙发' in layers.first.inner_text()
  click('生成效果图')
  l('.reveal').wait_for()
  assert '沙发' in l('.info').inner_text() and '森野' in l('.info').inner_text()
  page.wait_for_timeout(250)
  page.screenshot(path='./result.png')
  click('提交审核')
  page.get_by_text('待审核',exact=True).wait_for()
  l('[title=关闭]').click()
  l('.account').click();l('.entry').filter(has_text='陈远').click()
  l('.account').filter(has_text='陈远').wait_for()
  l('nav button').nth(2).click()
  l('.entry').first.click()
  click('通过并采用')
  page.get_by_text('已采用',exact=True).wait_for()
  print('approved')
  l('[title=关闭]').click()
  l('.crumbs').click();l('[placeholder="房源地址 / 编号"]').fill("测试房源")
  l('[placeholder="项目名称"]').fill('测试项目');l('[placeholder="房间名称，如 主卧"]').fill('卧室')
  click('创建并上传房间图')
  l('input[type=file]').set_input_files('src/main/resources/demo/room.jpg')
  l('.selection').wait_for()
  print('room ok')
  l('[title=新增家具]').click()
  for k,v in dict(title="核桃椅",code="NK-"+str(__import__('time').time()),spec="胡桃色",category="单椅").items():
   l('[name='+k+']').fill(v)
  l('input[type=file]').set_input_files('src/main/resources/demo/2.png')
  click('加入家具库')
  l('.chosen').filter(has_text='核桃椅').wait_for()
  print('new SKU ok')
  click('蒙版');drag('canvas',40,40);click('完成')
  click('生成效果图')
  click('清除蒙版并返回')
  click('生成效果图');l('.reveal').wait_for()
  click('重新生成');l('.reveal').wait_for()
  print('regenerated')
  l('[title=关闭]').click()
  l('.tile').filter(has_text='琥珀木扶手椅').click()
  yaw=page.get_by_label('左右转向',exact=True)
  pitch=page.get_by_label('俯仰',exact=True)
  for angle in (90,180,-45):
   yaw.fill(str(angle))
   l('.bar button:nth-last-child(2):enabled').wait_for()
   assert 'yaw='+str(angle)+'&' in l('.mini img').get_attribute('src')
  pitch.fill('12')
  click('保存草稿')
  page.get_by_text('草稿已保存到当前房间').wait_for()
  page.reload()
  l('.selection').wait_for()
  assert yaw.input_value()=='-45' and pitch.input_value()=='12'
  click('角度归零')
  assert yaw.input_value()=='0' and pitch.input_value()=='0'
  print('turntable angles restored and reset')
 except:
  print(page.locator('body').inner_text()[-600:])
  page.screenshot(path='./failure.png')
  raise
 b.close()
