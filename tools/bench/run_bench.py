import json,sys,os,random,collections
import numpy as np
from PIL import Image,ImageDraw
from ai_edge_litert.interpreter import Interpreter
B,A=sys.argv[1],sys.argv[2]
LBL=[l.strip() for l in open(A+'/labels.txt') if l.strip()]
mob=Interpreter(A+'/nsfw_mobilenet_v2_f16.tflite'); mob.allocate_tensors()
nud=Interpreter(A+'/nudenet_320n_f16.tflite'); nud.allocate_tensors()
NL=["FEMALE_GENITALIA_COVERED","FACE_FEMALE","BUTTOCKS_EXPOSED","FEMALE_BREAST_EXPOSED","FEMALE_GENITALIA_EXPOSED","MALE_BREAST_EXPOSED","ANUS_EXPOSED","FEET_EXPOSED","BELLY_COVERED","FEET_COVERED","ARMPITS_COVERED","ARMPITS_EXPOSED","FACE_MALE","BELLY_EXPOSED","MALE_GENITALIA_EXPOSED","ANUS_COVERED","FEMALE_BREAST_COVERED","BUTTOCKS_COVERED"]
EXPL={"FEMALE_BREAST_EXPOSED","FEMALE_GENITALIA_EXPOSED","MALE_GENITALIA_EXPOSED","BUTTOCKS_EXPOSED","ANUS_EXPOSED"}
SUG={"FEMALE_BREAST_COVERED","BUTTOCKS_COVERED","FEMALE_GENITALIA_COVERED"}
FEM={"FACE_FEMALE","FEMALE_BREAST_EXPOSED","FEMALE_BREAST_COVERED","FEMALE_GENITALIA_EXPOSED","FEMALE_GENITALIA_COVERED"}
def run(it,x):
    it.set_tensor(it.get_input_details()[0]['index'],x); it.invoke(); return it.get_tensor(it.get_output_details()[0]['index'])
def mobile(img):
    n=mob.get_input_details()[0]['shape'][1]
    x=(np.asarray(img.resize((n,n),Image.BILINEAR),dtype=np.float32)/255)[None]
    s=run(mob,x)[0]; return dict(zip(LBL,map(float,s)))
def risk(s):
    k=max(('porn','hentai','sexy'),key=lambda k:s.get(k,0)); return k,s.get(k,0)
def body(img):
    w,h=img.size; sc=320/max(w,h); sq=Image.new('RGB',(320,320))
    sq.paste(img.resize((max(1,int(w*sc)),max(1,int(h*sc))),Image.BILINEAR),(0,0))
    x=(np.asarray(sq,dtype=np.float32)/255)[None]
    o=run(nud,x)[0]
    if o.shape[0]!=22: o=o.T
    return dict(zip(NL,map(float,o[4:].max(axis=1))))
def merge(a,b):
    if a is None: return b
    if b is None: return a
    return {k:max(a.get(k,0),b.get(k,0)) for k in set(a)|set(b)}
def classify(b):
    if b is None: return ('none',None,0)
    e=max(((k,v) for k,v in b.items() if k in EXPL),key=lambda t:t[1])
    if e[1]>=0.30: return ('nudity',)+e
    s=max(((k,v) for k,v in b.items() if k in SUG),key=lambda t:t[1])
    if s[1]>=0.45: return ('suggestive',)+s
    return ('none',None,0)
W,H=1080,2400
def tiles():
    side=W; return [(0,s,W,s+side) for s in sorted({0,(H-side)//2,H-side})]
def pick(boxes,whole):
    us=[b for b in boxes if b[2]-b[0]>=160 and b[3]-b[1]>=160 and (b[2]-b[0])*(b[3]-b[1])<=W*H*0.6]
    us.sort(key=lambda b:-(b[2]-b[0])*(b[3]-b[1])); kept=[]
    def inter(a,b): return max(0,min(a[2],b[2])-max(a[0],b[0]))*max(0,min(a[3],b[3])-max(a[1],b[1]))
    for b in us:
        if any(inter(k,b)>=(b[2]-b[0])*(b[3]-b[1])*0.7 for k in kept): continue
        kept.append(b)
        if len(kept)==3: break
    return kept if kept else (tiles() if whole>=0.10 else [])
def cover(img,w,h):
    r=max(w/img.width,h/img.height); im=img.resize((int(img.width*r)+1,int(img.height*r)+1))
    l=(im.width-w)//2; t=(im.height-h)//2; return im.crop((l,t,l+w,t+h))
def screen(kind,imgs):
    s=Image.new('RGB',(W,H),(0,0,0) if kind in('full','full_noview','call') else (255,255,255)); d=ImageDraw.Draw(s); boxes=[]
    if kind in('full','full_noview'):
        im=imgs[0]; r=W/im.width; im=im.resize((W,int(im.height*r))); y=(H-im.height)//2; s.paste(im,(0,y))
        if kind=='full': boxes=[(0,y,W,y+im.height)]
    elif kind=='chat':
        for i,y in enumerate((350,1350)):
            im=cover(imgs[i%len(imgs)],760,860); s.paste(im,(280,y)); boxes.append((280,y,1040,y+860))
            d.rectangle((40,y-150,700,y-60),fill=(230,230,230))
    elif kind=='feed':
        d.rectangle((0,0,W,200),fill=(245,245,245)); im=cover(imgs[0],W,W); s.paste(im,(0,300)); boxes=[(0,300,W,300+W)]
        for y in (1450,1550,1650): d.rectangle((40,y,1000,y+50),fill=(220,220,220))
    elif kind=='call':
        for i in range(6):
            x,y=(i%2)*540,(i//2)*800; im=cover(imgs[i%len(imgs)],536,796); s.paste(im,(x+2,y+2)); boxes.append((x+2,y+2,x+538,y+798))
    return s,boxes
def pipeline(kind,imgs):
    s,boxes=screen(kind,imgs)
    ws=mobile(s); wl,wsc=risk(ws)
    best=None; rbody=None
    for b in pick(boxes,wsc):
        c=s.crop(b); sc=mobile(c); l,v=risk(sc)
        if best is None or v>best[1]: best=(l,v)
        if v>=0.30: rbody=merge(rbody,body(c))
    verdict=best if best and best[1]>wsc else (wl,wsc)
    wbody=body(s) if wsc>=0.30 else None
    first=merge(wbody,rbody)
    sqb=None
    if wbody is not None and classify(first)[0]!='nudity':
        for t in tiles(): sqb=merge(sqb,body(s.crop(t)))
    old=classify(first); new=classify(merge(first,sqb))
    def judged(b): return verdict[1]+(0.10 if b and any(b.get(k,0)>=0.40 for k in FEM) else 0)
    o320 = 'flag' if old[0]=='nudity' else '-'
    o318 = 'flag' if old[0]=='nudity' or (old[0]=='suggestive' and judged(first)>=0.5) else '-'
    if new[0]=='nudity' and new[2]>=0.60: n='flag'
    elif new[0]=='nudity' or (new[0]=='suggestive' and judged(merge(first,sqb))>=0.5): n='held'
    else: n='-'
    return dict(kind=kind,whole=round(wsc,3),verdict=round(verdict[1],3),old=old,new=new,r320=o320,r318=o318,rnew=n,sq=sqb is not None,
                newpart=(new[1],round(new[2],2)),body=merge(first,sqb),bodyfirst=first)
groups=json.load(open(B+'/groups.json'))
groups['swimwear_women']=json.load(open(B+'/swim_ids.json'))
import glob; random.seed(3); res=[]
for g,ids in groups.items():
    ims=[Image.open(('%s/swim/%012d.jpg' if g=='swimwear_women' else '%s/img/%012d.jpg')%(B,i)).convert('RGB') for i in ids]
    for i,im in enumerate(ims):
        for k in ('full','full_noview','chat','feed'):
            r=pipeline(k,[im, ims[(i+1)%len(ims)]]); r.update(group=g,id=ids[i]); res.append(r)
    for j in range(0,len(ims),6):
        r=pipeline('call',ims[j:j+6] or ims[:6]); r.update(group=g,id=ids[j]); res.append(r)
    print(g,'done',file=sys.stderr)
json.dump(res,open(B+'/results.json','w'),default=str)
