"""앱의 MCP 서버를 부르는 시험 도구: python3 hls_mcp.py <도구> [JSON] [그림을 쓸 png]"""
TIMEOUT=110
import sys,json,base64,urllib.request
def call(tool,args=None,png=None,key='hlstest',port=47711):
    body=json.dumps({"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":tool,"arguments":args or {}}}).encode()
    r=urllib.request.Request(f'http://127.0.0.1:{port}/mcp',body,{'Content-Type':'application/json','Accept':'application/json, text/event-stream','Authorization':'Bearer '+key})
    o=json.load(urllib.request.urlopen(r,timeout=TIMEOUT))['result']; out=[]
    for c in o['content']:
        if c['type']=='image':
            if png: open(png,'wb').write(base64.b64decode(c['data']))
            out.append('[그림]')
        else: out.append(c['text'])
    return bool(o.get('isError')),'\n'.join(out)
if __name__=='__main__':
    a=sys.argv; print(*call(a[1],json.loads(a[2]) if len(a)>2 else None,a[3] if len(a)>3 else None))
