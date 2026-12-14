"""ComfyUI SKU test. Python 3.9+, standard library, loopback connections only."""
import argparse
import copy
import http.client
import json
from pathlib import Path
import re
import sys
import time
from urllib.parse import urlencode, quote
import uuid

ROOT = Path(__file__).resolve().parent
FILES = ["01-room.jpg", "02-layout.png", "03-sofa.png", "04-chair.jpg", "05-table.png"]
LABELS = ["房间原图", "家具粗摆图", "沙发商品图", "扶手椅商品图", "圆茶几商品图"]
ORDER = {1: [2], 2: [1, 2], 3: [2, 3, 4], 4: [2, 3, 4, 5], 5: [1, 2, 3, 4, 5]}
MATCH = re.compile(r'mini.?max|min.?max|海螺|hailuo|(?<![a-z0-9])h[ ._-]?3(?![0-9])', re.I)


class Local:
    def __init__(self, port):
        self.port = port

    def call(self, path, data=None, content="application/json", raw=False, timeout=45):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=timeout)
        if isinstance(data, dict):
            data = json.dumps(data, ensure_ascii=False).encode()
        try:
            conn.request("GET" if data is None else "POST", path, body=data,
                         headers={"Content-Type": content} if data else {})
            res = conn.getresponse()
            body = res.read()
            if res.status != 200:
                try:
                    problem = json.loads(body)
                    ids = ", ".join(problem.get("node_errors", {}))
                except Exception:
                    ids = ""
                raise RuntimeError(f"{path.split('?')[0]} HTTP {res.status}" +
                                   (f"，检查节点 {ids}" if ids else ""))
            return body if raw else json.loads(body)
        finally:
            conn.close()

    def upload(self, number, uid):
        f = ROOT / "images" / FILES[number - 1]
        name = f"sku_{uid}_{f.name}"
        boundary = "sku" + uuid.uuid4().hex
        mime = "image/png" if f.suffix == ".png" else "image/jpeg"
        data = (f'--{boundary}\r\nContent-Disposition: form-data; name="image"; '
                f'filename="{name}"\r\nContent-Type: {mime}\r\n\r\n').encode()
        data += f.read_bytes() + f'\r\n--{boundary}--\r\n'.encode()
        result = self.call("/upload/image", data, "multipart/form-data; boundary="+boundary)
        return "/".join(v for v in (result.get("subfolder"), result["name"]) if v)

    def get_result(self, pid, out, final_ids, minutes):
        deadline = time.monotonic() + minutes * 60
        key = quote(pid, safe="")
        while time.monotonic() < deadline:
            rec = self.call("/history/" + key).get(pid)
            if not rec:
                time.sleep(2)
                continue
            status = rec.get("status", {})
            if status.get("status_str") == "error":
                for kind, info in status.get("messages", []):
                    if kind == "execution_error":
                        raise RuntimeError(f"节点 {info.get('node_id')} 失败，详见 ComfyUI 控制台。")
                raise RuntimeError("任务中止，请检查 ComfyUI 日志。")
            saved = []
            for nid, value in rec.get("outputs", {}).items():
                if nid not in final_ids:
                    continue
                for im in value.get("images", []):
                    ext = Path(im["filename"]).suffix.lower()
                    if ext not in [".jpg", ".jpeg", ".png", ".webp"]:
                        continue
                    url = "/view?" + urlencode({k: im.get(k, "") for k in ("filename","subfolder","type")})
                    body = self.call(url, raw=True)
                    if not body.startswith((b"\x89PNG\r\n\x1a\n", b"\xff\xd8\xff", b"RIFF")):
                        raise RuntimeError("输出内容不是支持的图片。")
                    name = f"render-{len(saved)+1}{ext}"
                    (out / name).write_bytes(body)
                    saved.append(name)
            if saved:
                return saved
            if status.get("completed") or status.get("status_str") == "success":
                raise RuntimeError("任务结束但没有可读取的静态图，请在 ComfyUI 检查输出节点。")
            time.sleep(2)
        raise RuntimeError("等待超时，已提交的任务可能仍在运行。请查看队列，避免重复提交。")


def connect(port):
    for p in ([port] if port else [8188, 8000]):
        try:
            local = Local(p)
            stats = local.call("/system_stats", timeout=4)
            if isinstance(stats, dict) and "system" in stats and "devices" in stats:
                return local, stats
        except (OSError, RuntimeError, ValueError, http.client.HTTPException):
            continue
    raise RuntimeError("无法连接本机 ComfyUI。请启动它，若使用了其他端口，运行 run.py --port 端口号。")


def inspect(local, stats):
    catalog = local.call("/object_info")
    hits = set()
    for kind, entry in catalog.items():
        for name in (kind, entry.get("display_name", "")):
            if isinstance(name, str) and MATCH.search(name):
                hits.add(name)
        for arg in entry.get("input", {}).get("required", {}).values():
            if isinstance(arg, list) and arg and isinstance(arg[0], list):
                for option in arg[0]:
                    if isinstance(option, str) and len(option) < 180 and MATCH.search(option) and not re.search(r"https?://|key=|token=|secret=|bearer |@|\n",option,re.I):
                        hits.add(option.replace(chr(92),'/').split('/')[-1])
    report = {"port": local.port, "comfyui": stats["system"].get("comfyui_version"),
              "devices": [dev.get("type") for dev in stats["devices"]],
              "matching_node_or_model_names": sorted(hits)[:40],
              "node_count": len(catalog)}
    (ROOT / "diagnostic.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf8")
    print("本机检查已完成。候选名称仅供核对，不代表已识别模型。")
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return catalog


def read_graph(path):
    graph = json.loads(path.read_text(encoding="utf-8-sig"))
    if isinstance(graph, dict) and isinstance(graph.get("prompt"), dict) and "class_type" not in graph["prompt"]:
        graph = graph["prompt"]
    if not isinstance(graph, dict) or not graph or not all(
            isinstance(n, dict) and "class_type" in n and isinstance(n.get("inputs"), dict)
            for n in graph.values()):
        raise ValueError("请在 ComfyUI 导出 API 格式的工作流 JSON，普通画布 JSON 无法提交。")
    return graph


def upstream(graph, targets):
    todo, found = list(targets), set()
    while todo:
        key = todo.pop()
        if key in found:
            continue
        found.add(key)
        for val in graph[key]["inputs"].values():
            if isinstance(val, list) and len(val)==2 and str(val[0]) in graph and isinstance(val[1],int):
                todo.append(str(val[0]))
    return found


def prompt_for(numbers):
    roles = "，".join(f"图{i}为{LABELS[n-1]}" for i,n in enumerate(numbers,1))
    return roles + "。若某件商品没有独立参考图，以粗摆图中该件外观为准。\n" + (ROOT/"prompt.txt").read_text(encoding="utf8")


def plan(graph, catalog, ids=None, target=None):
    # Restrict the job to paths leading to the requested image output.
    finals = [i for i,n in graph.items() if n["class_type"]=="SaveImage"]
    if not finals:
        finals = [i for i,n in graph.items() if n["class_type"]=="PreviewImage"]
    if not finals:
        raise ValueError("需要连接 SaveImage 或 PreviewImage 静态图片输出节点。")
    if len(finals)>1:
        print("可用输出节点", ", ".join(finals))
        selected = input("输入要测试的最终图片节点 ID：").strip()
        if selected not in finals:
            raise ValueError("未选中有效的图片输出节点。")
        finals = [selected]
    required = upstream(graph, finals)
    job = {i:copy.deepcopy(n) for i,n in graph.items() if i in required}
    missing = {n["class_type"] for n in job.values()}-set(catalog)
    if missing:
        raise ValueError("本机缺少节点 "+", ".join(sorted(missing)))
    loaders = [i for i,n in job.items() if n["class_type"]=="LoadImage"]
    if not loaders:
        raise ValueError("选定输出没有连接标准 LoadImage 节点，请提供图像编辑工作流。")
    for i in loaders:
        print("LoadImage", i, job[i].get("_meta",{}).get("title",""), job[i]["inputs"].get("image",""))
    if not ids:
        titled = {str(n.get("_meta",{}).get("title","")).lower(): i for i,n in job.items() if i in loaders}
        auto = [titled[f"sku{k}"] for k in range(1,6) if f"sku{k}" in titled]
        if len(loaders)==1:
            ids = loaders
        elif len(auto)==len(loaders) and len(auto) in ORDER and all("sku"+str(k) in titled for k in ORDER[len(auto)]):
            ids = auto
        else:
            print("按模型接收图片的顺序填入节点 ID，逗号分隔。只填 1 个时只传粗摆图，2 个为原房间和粗摆图，5 个为原房间、粗摆、沙发、单椅、茶几。")
            ids = [x.strip() for x in input("输入节点 ID：").replace("，",",").split(",")]
    if len(ids) not in ORDER or len(set(ids))!=len(ids) or not set(ids)<=set(loaders):
        raise ValueError("图片节点无效，需选 1 至 5 个不同的 LoadImage 节点。")
    choices = {}
    for i,n in job.items():
        for k,v in n["inputs"].items():
            if isinstance(v,str) and (k.lower() in ("prompt","text","positive","positive_prompt","instruction","instructions") or "{{SKU_PROMPT}}" in v):
                choices[i+"."+k] = (i,k,v)
    marked = [name for name,(_,_,v) in choices.items() if "{{SKU_PROMPT}}" in v]
    if not target and len(marked)==1:
        target=marked[0]
    if not target:
        for key,(i,k,v) in choices.items():
            print("提示词候选",key,job[i]["class_type"],job[i].get("_meta",{}).get("title",""),v[:36])
        if not choices:
            raise ValueError("没有可替换的正向文本。请把正向提示词改为 {{SKU_PROMPT}} 再导出。")
        target = input("输入正向提示词字段（例如 6.text）：").strip()
    if target not in choices:
        raise ValueError("未找到有效的正向提示词字段。")
    i,k,v=choices[target]
    numbers=ORDER[len(ids)]
    text=prompt_for(numbers)
    job[i]["inputs"][k]=v.replace("{{SKU_PROMPT}}", text) if "{{SKU_PROMPT}}" in v else text
    return job, list(zip(ids,numbers)), target, finals


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("workflow",nargs="?",type=Path)
    parser.add_argument("--port",type=int,choices=None)
    parser.add_argument("--check",action="store_true")
    parser.add_argument("--images",help="Comma-separated LoadImage IDs in intended reference order")
    parser.add_argument("--positive",help="Node ID and positive input, e.g. 6.text")
    parser.add_argument("--minutes",type=int,default=30)
    args=parser.parse_args()
    local,stats=connect(args.port)
    catalog=inspect(local,stats)
    path=args.workflow or ROOT/"workflow_api.json"
    if args.check or not path.is_file():
        print("仅检查，未运行模型。诊断文件在", ROOT / "diagnostic.json")
        if not path.is_file():
            print("要测试请把自己的 API 工作流命名为 workflow_api.json，放在 run.py 旁。")
        return
    graph=read_graph(path)
    job, refs, target, finals = plan(graph,catalog,args.images.split(",") if args.images else None,args.positive)
    print("将执行以下节点：", ", ".join(sorted({n["class_type"] for n in job.values()})))
    for i,n in job.items():
        for k,v in n["inputs"].items():
            if k in ("ckpt_name","unet_name","model_name","model","batch_size","seed","denoise") and isinstance(v,(str,int,float)):
                print(i,k,str(v)[:110])
    for i,num in refs:
        print("图片节点",i," ← ",FILES[num-1])
    print("正向文本",target,"  图片输出",finals[0])
    print("仅运行自己信任的工作流。模型、批量和计费沿用该工作流；云节点可能向供应商发送图片并产生费用。")
    if input("确认上面顺序正确、使用预期模型，并提交一次测试？输入 RUN 执行：").strip()!="RUN":
        print("已取消。没有上传图片或提交任务。")
        return
    uid=uuid.uuid4().hex[:12]
    out=ROOT/"results"/uid
    out.mkdir(parents=True)
    for i,num in refs:
        job[i]["inputs"]["image"]=local.upload(num,uid)
    if job[finals[0]]["class_type"]=="SaveImage":
        job[finals[0]]["inputs"]["filename_prefix"]="SKU_Test/"+uid
    pid=local.call("/prompt",{"prompt":job,"client_id":str(uuid.uuid4())},timeout=120)["prompt_id"]
    print("已提交",pid,"，等待出图。关闭窗口不会取消队列中的任务。",flush=True)
    meta={"prompt_id":pid,"images":[FILES[num-1] for _,num in refs],"prompt_field":target,"output":finals[0]}
    def record():
        (out/"run.json").write_text(json.dumps(meta,indent=2,ensure_ascii=False),encoding="utf8")
    record()
    meta["results"]=local.get_result(pid,out,finals,args.minutes)
    record()
    print("本机输出",out)


if __name__=="__main__":
    try:
        main()
    except (OSError, ValueError, RuntimeError, KeyError, http.client.HTTPException, EOFError, KeyboardInterrupt) as e:
        print("未完成：",e)
        sys.exit(1)
