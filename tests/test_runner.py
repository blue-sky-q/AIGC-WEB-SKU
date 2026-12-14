"""Protocol smoke test. Does not run a model or call any external endpoint."""
import contextlib
import io
import json
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import threading
import unittest
from unittest.mock import patch

BASE = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(BASE))
import run


def sample(n=5):
    nodes = {str(i): {"class_type":"LoadImage","inputs":{"image":"old.png"},
                      "_meta":{"title":"SKU"+str(num)}} for i,num in enumerate(run.ORDER[n],1)}
    refs = {"ref"+k:[k,0] for k in nodes}
    nodes["6"] = {"class_type":"FixtureModel","inputs":{"instruction":"{{SKU_PROMPT}}",**refs}}
    nodes["7"] = {"class_type":"SaveImage","inputs":{"images":["6",0],"filename_prefix":"demo"}}
    nodes["8"] = {"class_type":"Unrelated","inputs":{}}
    return nodes


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def reply(self, obj):
        self.send_response(200)
        self.end_headers()
        self.wfile.write(obj if isinstance(obj,bytes) else json.dumps(obj).encode())

    def do_GET(self):
        if self.path=="/system_stats":
            return self.reply({"system":{"comfyui_version":"fixture"},"devices":[]})
        if self.path=="/object_info":
            return self.reply({"LoadImage":{}, "SaveImage":{},
                               "FixtureModel":{"input":{"required":{"model":[["test-H3.safetensors"]]}}}})
        if self.path=="/history/fixture1":
            return self.reply({"fixture1":{"outputs":{"7":{"images":[{"filename":"test.png","type":"output"}]}},
                                      "status":{"status_str":"success","completed":True}}})
        if self.path.startswith("/view?"):
            return self.reply((BASE/"images"/run.FILES[1]).read_bytes())
        self.send_error(404)

    def do_POST(self):
        body = self.rfile.read(int(self.headers["Content-Length"]))
        if self.path=="/upload/image":
            self.server.uploads.append(body)
            return self.reply({"name":str(len(self.server.uploads))+".png","subfolder":"test"})
        if self.path=="/prompt":
            self.server.jobs.append(json.loads(body)["prompt"])
            return self.reply({"prompt_id":"fixture1"})
        self.send_error(404)


class TestRun(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        for f in ("run.py","prompt.txt"):
            shutil.copy(BASE/f,self.root/f)
        shutil.copytree(BASE/"images",self.root/"images")
        self.server=HTTPServer(("127.0.0.1",0),Handler)
        self.server.uploads=[]
        self.server.jobs=[]
        threading.Thread(target=self.server.serve_forever,daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)

    def invoke(self,args=None,reply="RUN"):
        return subprocess.run([sys.executable,str(self.root/"run.py"),"--port",
                              str(self.server.server_port)]+(args or []),input=reply+"\n",
                              cwd=self.root,text=True,capture_output=True,timeout=20)

    def workflow(self,graph):
        (self.root/"workflow_api.json").write_text(json.dumps(graph))

    def test_full(self):
        self.workflow(sample())
        p=self.invoke()
        self.assertEqual(p.returncode,0,p.stdout+p.stderr)
        self.assertEqual(len(self.server.jobs),1)
        graph=self.server.jobs[0]
        self.assertNotIn("8",graph)
        self.assertEqual(len(self.server.uploads),5)
        for i,f in enumerate(run.FILES,1):
            self.assertIn((BASE/"images"/f).read_bytes(),self.server.uploads[i-1])
            self.assertEqual(graph[str(i)]["inputs"]["image"],f"test/{i}.png")
        self.assertIn("图5为圆茶几",graph["6"]["inputs"]["instruction"])
        self.assertEqual(next(self.root.glob("results/*/render-1.png")).read_bytes(),
                         (BASE/"images"/run.FILES[1]).read_bytes())

    def test_single(self):
        self.workflow(sample(1))
        p=self.invoke()
        self.assertEqual(p.returncode,0,p.stdout)
        self.assertEqual(len(self.server.uploads),1)
        self.assertIn(b'02-layout.png',self.server.uploads[0])
        self.assertIn("图1为家具粗摆图",self.server.jobs[0]["6"]["inputs"]["instruction"])

    def test_diagnostic(self):
        p=self.invoke()
        self.assertEqual(p.returncode,0,p.stdout)
        data=json.loads((self.root/"diagnostic.json").read_text())
        self.assertEqual(data["matching_node_or_model_names"],["test-H3.safetensors"])
        self.assertFalse(self.server.jobs or self.server.uploads)

    def test_cancel(self):
        self.workflow(sample(2))
        self.assertEqual(self.invoke(reply="").returncode,0)
        self.assertFalse(self.server.jobs or self.server.uploads)

    def test_plain_canvas_and_missing_model(self):
        for graph in ({"nodes":[],"links":[]},sample()):
            if "6" in graph:graph["6"]["class_type"]="Unavailable"
            self.workflow(graph)
            self.assertNotEqual(self.invoke().returncode,0)
            self.assertFalse(self.server.jobs or self.server.uploads)

    def test_reject_bad_mapping(self):
        self.workflow(sample())
        self.assertNotEqual(self.invoke(["--images","1,1"]).returncode,0)
        self.assertFalse(self.server.jobs or self.server.uploads)


if __name__=="__main__":
    unittest.main()
