import json,re,random,sys
B=sys.argv[1]
d=json.load(open(B+'/annotations/captions_val2017.json'))
caps={}
for a in d['annotations']: caps.setdefault(a['image_id'],[]).append(a['caption'].lower())
KIDS=re.compile(r'\b(child|children|kid|kids|boy|boys|girl|girls|baby|babies|toddler|infant|young|little|teen|teenager|son|daughter|youngster|student)\b')
G={
 'swim_beach':r'\b(bikini|swimsuit|swim suit|swimming|bathing suit|wetsuit|surfer|surfboard|beach)\b',
 'shirtless':r'\b(shirtless|no shirt|without a shirt|topless|bare chest)\b',
 'bed_couch':r'\b(bed|laying|lying|couch|sofa)\b',
 'face_selfie':r'\b(selfie|close up of a (man|woman)|face|mirror|smiling)\b',
 'group':r'\b(group of (people|men|women|friends)|crowd|team|wedding|party|family)\b',
 'work':r'\b(office|laptop|computer|desk|kitchen|chef|construction|worker|farmer|working)\b',
 'sport_gym':r'\b(tennis|skateboard|baseball|ski|skiing|frisbee|soccer|running|exercise|yoga|gym)\b',
 'phone_video':r'\b(cell phone|phone|video|camera|television|tv|screen)\b',
}
random.seed(7); out={}
ids=list(caps); random.shuffle(ids)
used=set()
for g,rx in G.items():
    r=re.compile(rx); n=0
    for i in ids:
        if i in used: continue
        c=' '.join(caps[i])
        if KIDS.search(c) or not re.search(r'\b(man|men|woman|women|person|people|lady|guy|player|surfer|couple)\b',c): continue
        if r.search(c): out.setdefault(g,[]).append(i); used.add(i); n+=1
        if n>=50: break
json.dump(out,open(B+'/groups.json','w'))
for g,v in out.items(): print(g,len(v))
for g,v in out.items():
    for i in v: print('%012d'%i, file=open(B+'/ids.txt','a'))
