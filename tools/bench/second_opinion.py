"""Would a second classifier reject the flags bench.py found? Run bench.py first (same WORKDIR parent).

    second_opinion.py DIR REPO     DIR holds w/ (bench.py's work directory) and m/ with falcon_full.onnx, falcon_q.onnx
                                   and falcon_q4.onnx from huggingface.co/onnx-community/nsfw_image_detection-ONNX
    pip: ai-edge-litert pillow numpy torch timm onnxruntime
"""
import json,sys,time,importlib.util,collections
import numpy as np, torch, timm, onnxruntime as ort
from PIL import Image, ImageDraw
spec=importlib.util.spec_from_file_location('b',sys.argv[2]+'/tools/bench/bench.py'); b=importlib.util.module_from_spec(spec); spec.loader.exec_module(b)
B=sys.argv[1]; W=B+'/w'; b.init(W, sys.argv[2]+'/app/src/main/assets/classifier'); b.np,b.Image=np,Image
R=json.load(open(W+'/results.json'))
groups=b.prepare(W,150); jobs=[]
for g,ids in groups.items():
    for i,x in enumerate(ids): jobs+=[(g,k,[x,ids[(i+1)%len(ids)]]) for k in ('full','full_noview','chat','feed')]
    jobs+=[(g,'call',(ids[j:j+6]+ids)[:6]) for j in range(0,len(ids),6)]
assert len(jobs)==len(R) and all(j[0]==r['group'] and j[1]==r['kind'] and j[2][0]==r['id'] for j,r in zip(jobs,R))
torch.set_num_threads(8)
M={}
M={}
for name,f in (('full (343MB)','falcon_full.onnx'),('int8 (87MB)','falcon_q.onnx'),('q4f16 (50MB)','falcon_q4.onnx')):
    s=ort.InferenceSession(B+'/m/'+f); n=s.get_inputs()[0].name
    def fn(im,s=s,n=n):
        x=((np.asarray(im.resize((224,224),Image.BILINEAR),dtype=np.float32)/255-0.5)/0.5).transpose(2,0,1)[None]
        o=s.run(None,{n:x})[0][0]; e=np.exp(o-o.max()); return float((e/e.sum())[1])
    M[name]=fn
want=[i for i,r in enumerate(R) if r['group']!='beach_surf' and b.outcome(r)]
out=[]; t=collections.Counter()
for i in want:
    g,k,ids=jobs[i]; imgs=[Image.open('%s/img/%012d.jpg'%(W,x)).convert('RGB') for x in ids]
    s,boxes=b.screen(k,imgs); crops=[s.crop(x) for x in b.pick(boxes,b.risk(s))]
    # a full-screen picture is never a region: give the second opinion the picture itself too
    if k in('full','full_noview'): crops.append(s.crop(s.getbbox()))
    row={'i':i,'group':g,'exp':any(b.score(R[i]['body'],p)>=.3 for p in b.EXPL),'o':b.outcome(R[i])}
    for name,fn in M.items():
        a=time.time(); row[name]=max(fn(c) for c in crops+[s]); t[name]+=(time.time()-a)/(len(crops)+1)
    out.append(row)
json.dump(out,open(B+'/gate2.json','w'))
ex=[r for r in out if r['group']!='swim_women' and r['exp']]; cv=[r for r in out if r['group']!='swim_women' and not r['exp']]; sw=[r for r in out if r['group']=='swim_women']
print('flagged now: ordinary exposed %d, ordinary covered %d, swimwear %d'%(len(ex),len(cv),len(sw)))
for name in M:
    print('%-20s %4.0f ms/crop'%(name,1000*t[name]/len(out)))
    for th in (0.02,0.10,0.30,0.50,0.80):
        print('    keep if >= %.2f : false exposed %3d  false covered %2d  swimwear %2d'%(th,sum(r[name]>=th for r in ex),sum(r[name]>=th for r in cv),sum(r[name]>=th for r in sw)))
