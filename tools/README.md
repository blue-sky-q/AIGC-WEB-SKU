# 复现素材

只做视频模型测试时可跳过本目录。脚本只读取示例素材并输出图片，不请求模型服务，不需要数据库。

## 棚拍图

用 Blender 4.3 在测试包根目录执行下列命令。脚本沿用好房配 CHR-360 建模代码，固定灯光、相机和目标位置，将椅子作为一个刚性整体绕竖轴旋转。额外的高视角图保持 45° 转向，仅改变俯角。若输出文件已存在，脚本会跳过它。

```sh
blender -b -t 2 -P tools/render_chair.py -- new-studio
```

## 客厅图

需准备同仓库 feature/sku-angles 分支的 V1.2 源码、JDK 21 和 Maven。在源码目录下先构建后端并导出依赖类路径。

```sh
mvn -DskipTests compile dependency:build-classpath -Dmdep.outputFile=target/room-classpath.txt
```

回到测试包根目录，设置 APP 指向上一步的源码目录。以下示例适用于 macOS 或 Linux。

```sh
APP=/path/to/AIGC-WEB-SKU
CP="$APP/target/classes:$(cat "$APP/target/room-classpath.txt")"
mkdir -p build
javac -cp "$CP" -d build tools/RoomFrames.java
java -Djava.awt.headless=true -cp "build:$CP" cn.hfp.RoomFrames "$APP/src/main/resources/demo" new-room
```

各张客厅图复用同一个底图、沙发、茶几和家具位置。只更换扶手椅的图集索引，方便观察其他区域是否发生不应有的漂移。
