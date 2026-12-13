# AIGC-WEB-SKU
SKU照片aigc处理

## 好房配 · 家具试摆 V1

独立运行，包含房源信息、项目、房间、家具库、单件试摆、版本、异步出图、主管审核和企业隔离。示例户型与六件商品均为演示素材，图片由 AI 生成，参数为示例。没有连接现有好房配的用户、订单或商品系统。

## 微信小程序

[微信小程序源码](miniprogram/)与网页端共用后端和数据。支持相机与相册、SKU 录入、单指拖动、双指缩放旋转、蒙版、生成与对比、保存相册、草稿和主管审核。

用 Java 21 启动后端后，在微信开发者工具中导入 `miniprogram/`。详见[本地运行、真机配置和自动验证](docs/wechat.md)。

## 运行和体验

从 GitHub 下载源码后，请先按下文「从源码构建」打包。若已有运行包 studio.jar，使用 Java 21 在可写目录执行以下命令。演示模式允许切换身份，建议只在本机使用。

```sh
java -jar studio.jar --server.address=127.0.0.1
```

打开 http://127.0.0.1:3000/ 。默认 H2 文件库位于启动目录下的 data/studio.mv.db。重启可保留数据，端口可通过 PORT 修改。运行包已内置前端。

1. 左上角项目名称可切换房间或创建项目。上传 JPG 或 PNG，前端按比例压缩至长边最多 1536 像素。在新底图上重新开始时，旧效果图仍保留在方案记录内。
2. 在家具库点选或拖入一件商品。右上角加号可录入自有 SKU。优先用透明底 PNG。对于纯白背景，可勾选去白，只移除与边界相连且 RGB 每通道均至少 242 的像素，之后自动裁边。浅色商品、复杂背景及内部空隙需人工核对。
3. 拖动蓝框、四角或顶部手柄调整位置、等比大小和角度。翻转、删除、撤销和重做均在工具栏。按住看原图可检查底图。保存草稿和生成操作都会创建版本，未保存的移动只在浏览器内有效。
4. 点击生成效果图。默认本地合成叠加真实商品图和接触阴影，适合空房。同样的位置和商品会得到相同结果。需要清除旧家具时，选择蒙版涂抹区域，并配置下文的云端引擎。
5. 拖动分界线对比原图，可下载、继续编辑、重新生成或提交审核。在右上角账号中切换到同企业主管陈远，打开当前房间的审核中心，核对位置、款式、光影后采用或填写原因退回。其他企业不应看到此房源。房间只保留一个当前采用指针，已批准的历史记录不被覆盖。

## 分析及验收边界

拖拽解决位置表达，无法从单张照片推断准确厘米尺寸。直接让模型重绘整室会增加款式、颜色、结构和室内其他区域变化的风险。因此 V1 采用分享方案的分步模式 B。后端从底图像素坐标重建蒙版，仅从供应商响应中复制选区，最后按保存的变换重绘原始商品 PNG，并加接触阴影和可见标记。该方法优先保证商品图可追溯，无法自动判断透视、前后遮挡、环境色温与实际承重尺寸。室内配置仅供视觉参考，采购需现场核尺。

分享方案中的 85% 可用率和单张报价没有业务实测支持。建议先选 30–50 组获授权的图，按光线、视角、遮挡、背景复杂度分层，记录每次生成和主管首轮意见，以全部请求为分母记录失败率、首轮采用率、位置符合率、商品外观一致率、原家具清除率和房间保留率。按供应商账单总额除以采用张数计算单张有效成本。可将首轮采用率 75% 作为试点目标，未完成真实模型验收前不作可用率承诺。

## 从源码构建

需要 JDK 21、Maven 3.9+、Node 22.12+、npm。前端由 Vue 3、TypeScript、原生 Canvas 和 Vite 构建。Java 端为 Spring Boot 3.5、JDBC 和数据库任务表。

```sh
cd web
npm ci
npm run build
cd ..
mvn clean package
java -jar target/studio-1.0.0.jar --server.address=127.0.0.1
```

前端构建写入 src/main/resources/static。开发时将后端设为 PORT=3100，另一个终端在 web 目录执行 npm run dev。mvn test 运行隔离、版本状态、蒙版、白底处理及供应商模拟协议测试。tests/browser.py 为可选 Playwright 演示流程测试，在独立的空演示库启动后执行 python tests/browser.py 3000，需要 Python Playwright 和 /usr/bin/chromium。该脚本会新增测试数据，请勿对正式环境运行。

## 数据库与身份

MySQL 8 需要预建 utf8mb4 数据库，并为数据库用户授予本库建表与读写权限，应用启动时自动执行 schema.sql。按环境设置以下变量。

| 变量 | 说明 |
|---|---|
| DB_URL | 例如 jdbc:mysql://127.0.0.1:3306/hfp?serverTimezone=UTC |
| DB_USER、DB_PASSWORD | 通过服务端环境注入 |
| DEMO | 默认 true，演示环境允许直接切换账号。接入真实数据前设为 false 并使用独立的新库 |
| ACCOUNTS | 非演示模式，分号分隔多条记录，每条格式为 企业,账号,designer或manager,BCrypt哈希。企业及账号不可含逗号和分号。使用秘密管理系统注入，避免 shell 展开哈希中的美元符号 |
| DAILY_LIMIT、PROJECT_LIMIT | 企业和项目按 UTC 日的任务上限，默认 50、30。含重试和失败任务，排除草稿 |
| DOWNLOAD_DIR | 可选。演示分发时指定仅包含 source.zip、studio.jar、README.md 的目录。默认不开放下载 |

非演示模式无默认登录账号。可用 htpasswd -nBC 12 用户名 交互生成 BCrypt 哈希，取冒号后的部分。每家企业至少配置一名设计师和一名主管。设计师新建并拥有自己的项目，主管可以访问本企业所有项目，禁止本人审核本人。商品库在企业内共享。Demo 账号切换仅用于验证权限分支，无法保证演示数据保密。

## 云端修复

默认不调用外部服务。必须同时在服务端设置对应的 KEY 和 MODEL，重启后在画布下方生成设置中选择供应商。若使用真实照片，须获授权并核对供应商的数据处理和跨境条款。仅向指定供应商发送房间底图、蒙版和修复提示词。商品图由后端本地合成。

| 引擎 | 配置及假设 |
|---|---|
| OpenAI | OPENAI_KEY、OPENAI_MODEL，可选 OPENAI_URL。默认 images/edits，multipart 的 image 与同尺寸透明编辑区域 mask，响应需提供 data[0].b64_json |
| Seedream | SEEDREAM_KEY、SEEDREAM_MODEL，可选 SEEDREAM_URL。默认火山方舟 images/generations，房间与黑白蒙版以两张 data URL 输入，黑色表示编辑区。要求支持多图、2K、b64_json，蒙版仅作为视觉提示 |
| 估算费用 | OPENAI_COST_CNY、SEEDREAM_COST_CNY 可填写每次调用的人民币估算，未配置显示待核对。实际金额以账单为准 |

协议已用本地模拟 HTTP 服务验证。未使用商业密钥，模型型号、返回格式、参考图支持和效果需要在目标账号中复验。供应商若改变构图，选区内仍可能错位，尤其需检查接缝与水印。当前不含一次性三图重绘模式、深度估计、多件同屏和自动遮挡。

## 数据链路与对接

端点均以 /api/v1 开头。使用同源 HttpOnly 会话，写请求附加 X-Studio 值 studio，禁止将该标头当成登录凭证。

| 接口 | 作用 |
|---|---|
| GET、POST、DELETE /session | 查看身份、登录、登出 |
| GET /workspace | 当前有权访问的房源项目和房间、商品、引擎 |
| POST /rooms、POST /rooms/{id}/photo、POST /products | 创建项目或房间、上传底图、录入商品 |
| GET /assets/{id} | 企业和房间权限校验后的图片数据 |
| POST /ai-renders/draft、POST /ai-renders | 保存草稿或创建异步任务 |
| GET /ai-renders?roomId=…、GET /ai-renders/{id}、GET /ai-renders/{id}/result | 版本、状态、成图 |
| POST /ai-renders/{id}/retry、/confirm、/review | 重试创建新版本、提交审核、审核决定 |

创建任务时提供 projectId、roomId、skuId、roomImageId、placement、provider 和唯一 requestKey。placement 包含中心坐标 x 和 y、width、rotation、flipX、strokes。坐标单位是上传后的底图像素，旋转为顺时针角度，高度根据商品纵横比计算。strokes 为包含 size 与 points 的数组。每个点包含 x 和 y。前端调用示例见 web/src/App.vue 的 submit 函数。工作区首次访问会初始化租户锁记录。

服务端复核输入引用关系，按企业加锁计数，同房间仅允许一个活跃任务。同一操作者相同 requestKey 返回已有任务。单进程串行 Worker 领取任务，120 秒模型请求超时，通信异常或重启时处理中任务进入 UNKNOWN，避免自动重复计费。须先核对供应商记录。设计版本引用原图、SKU 版本、摆放、供应商、模型和提示词版本，保留时长、估算成本及审核记录。

正式集成时在 Studio.java 替换账号与授权，Store.java 映射已有房源、房间、SKU 和项目成员，Tasks.java 对接主系统草稿和审批。当前将图片保存在私有数据库 BLOB，便于单机部署。规模化前建议迁至私有对象存储、短时签名访问，增加任务租约与崩溃对账、版本迁移、登录限速、审计、备份、敏感照片保留与删除规则、HTTPS 和隐式生成标识。当前仅有可见预览或 AI 标记，未完成合规评估。请勿多实例共享同一任务表。

## 预览会话

独立运行默认使用 SameSite=Strict。只有在 HTTPS 跨站嵌入的演示环境，才启用 SPRING_PROFILES_ACTIVE=preview。此配置使用独立的 Secure、HttpOnly、SameSite=None、Partitioned 会话 Cookie。浏览器中嵌入页与独立标签页的身份可能不同。可用 python tests/preview.py 端口号 复测跨站预览、会话失效及存储不可用场景。

若尚未看到好房配界面，页面就一直显示登录中，请在登录当前 ChatGPT 账号的浏览器里用新标签页打开完整预览链接。云平台的访问验证独立于演示身份。
