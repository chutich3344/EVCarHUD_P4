import sys; sys.path.insert(0,'.')
import cv2,numpy as np,subprocess,tl_n as tl,arrow2
from PIL import Image,ImageDraw,ImageFont
from trk import NewTrack, COL, NAME
F='/home/user/repo/android-adas/app/src/main/assets/fonts/BeVietnamPro-Bold.ttf'
f16=ImageFont.truetype(F,16); f20=ImageFont.truetype(F,20); f26=ImageFont.truetype(F,26); f44=ImageFont.truetype(F,44)
tl.RY1=0.62; tl.ZOOM=(.30,.70,.25,.62,640,384); tl.MIN_DH=9.5; tl.VMAX=242; tl.NIGHT_V=80
def scan(im):
    o,_=tl.analyse(im); W=im.shape[1]; L=[]
    for l in o['lamps']:
        if not l['col']: continue
        sh=arrow2.shape(im,l['box'],l['col'])
        turn=sh[0] if sh and sh[0] in 'LR' and sh[2]>=0.03 else None
        L.append(dict(l,turn=turn))
    main=[x for x in L if not x['turn']]
    col=sec=None
    if main:
        m=max(main,key=lambda x:(x['box'][2]-x['box'][0])**2*x['conf']*(1-1.2*abs((x['box'][0]+x['box'][2])/2/W-0.5)))
        col=m['col']; mx=(m['box'][0]+m['box'][2])/2
        sec=m['cd'][0] if m['cd'] else None
        if sec is None:
            cc=[c for c in o['cds'] if c['col']==col]+[c for c in main if c['col']==col and c['cd']]
            if cc: sec=min(cc,key=lambda c:abs((c['box'][0]+c['box'][2])/2-mx))['cd'][0]
    go=''.join(sorted({x['turn'] for x in L if x['turn'] and x['col']=='G'}))
    st=(col,sec) if col else None
    lamps=[dict(box=x['box'],conf=x['conf'],col=x['col']) for x in main]
    return dict(state=st,lamps=lamps),go,L
class GoTrack:
    def __init__(s): s.seen={}
    def upd(s,t,go):
        for d in go:
            a=s.seen.get(d)
            s.seen[d]=[t,t,1] if (a is None or t-a[1]>2.5) else [a[0],t,a[2]+1]
        return ''.join(sorted(d for d,a in s.seen.items() if t-a[1]<=2.5 and a[2]>=2))
def run(src,a,b,P,title,per=0.45,fps=10):
    cap=cv2.VideoCapture(src); tr=NewTrack(True); gt=GoTrack(); nxt=a; t=a; L=[]; go=''; pkts=[]
    while t<b:
        cap.set(0,t*1000); ok,im=cap.read()
        if not ok: break
        if t>=nxt-1e-6:
            o,g,L=scan(im); tr.upd(t,o); go=gt.upd(t,g); nxt=t+per
        sec=tr.cur(t); pk='T2|-' if not tr.col else f"T2|{tr.col}|{sec if sec is not None else '-'}|{go or '-'}"
        if not pkts or pkts[-1][1]!=pk: pkts.append((round(t,1),pk))
        pil=Image.fromarray(cv2.cvtColor(im,cv2.COLOR_BGR2RGB)).convert('RGBA'); ov=Image.new('RGBA',pil.size,(0,0,0,0)); d=ImageDraw.Draw(ov)
        for x in L:
            c=COL[x['col']]; d.rectangle(x['box'],outline=c+(255,),width=2)
            lab=('mũi tên '+{'L':'trái','R':'phải'}[x['turn']]) if x['turn'] else 'chính?'
            d.text((x['box'][0],x['box'][3]+3),lab,font=f16,fill=c+(255,))
        x0=440; d.rounded_rectangle([x0,14,x0+400,124],18,fill=(10,12,16,225))
        if tr.col:
            for i,k in enumerate('RYG'):
                d.ellipse([x0+20,24+i*30,x0+40,44+i*30],fill=COL[k] if k==tr.col else (55,58,64))
            lab=NAME[tr.col]+((' · được '+'/'.join({'L':'rẽ trái','U':'đi thẳng','R':'rẽ phải'}[q] for q in go)) if go else '')
            d.text((x0+56,24),lab,font=f20,fill=COL[tr.col])
            if sec is not None: tw=d.textlength(str(sec),font=f44); d.text((x0+380-tw,50),str(sec),font=f44,fill=COL[tr.col])
        else: d.text((x0+56,50),'chưa thấy đèn',font=f20,fill=(140,140,150))
        d.text((x0+56,94),'gửi HUD: '+pk,font=f16,fill=(230,230,120))
        d.rounded_rectangle([12,650,1268,708],10,fill=(0,0,0,170)); d.text((24,656),title,font=f20,fill=(255,255,255))
        d.text((24,682),f"t={t-a:4.1f} s · khung xanh/đỏ = hộp đèn app thấy, chữ dưới hộp = app hiểu là đèn chính hay mũi tên rẽ",font=f16,fill=(210,210,215))
        P.stdin.write(np.asarray(Image.alpha_composite(pil,ov).convert('RGB')).tobytes()); t+=1/fps
    return pkts
if __name__=='__main__':
    D='/mnt/project-files/comma-openpilot/den-giao-thong/video-0312/'
    P=subprocess.Popen(['ffmpeg','-v','error','-y','-f','rawvideo','-pix_fmt','rgb24','-s','1280x720','-r','10','-i','-','-c:v','libx264','-pix_fmt','yuv420p','-crf','24',sys.argv[1]],stdin=subprocess.PIPE)
    p1=run(D+'ngay-0654-gian-8-den-trai-xanh-thang-do.mp4',0,10,P,'Sáng 3/12 06:54: giá dài, đỏ đi thẳng + mũi tên xanh rẽ trái')
    p2=run(D+'dem-1930-trai-xanh-thang-do-dem14.mp4',8,34,P,'Tối 2/12 19:30: rẽ trái xanh rồi đỏ, đi thẳng đỏ đếm 14 xuống 2, rồi xanh 60')
    P.stdin.close(); P.wait(); print(p1); print(p2)
