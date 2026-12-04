# Nhan hinh bong sang trong hop den bang so khop mau: tron / mui ten len / trai / phai (ban de port Kotlin)
import cv2,numpy as np
S=20
def _arrow(hw,sw,hh,S0=80):
    im=np.zeros((S0,S0),np.float32); c=S0/2; m=S0*0.1
    top=m; bot=S0-m; H=bot-top
    head=np.array([[c,top],[c-hw*H/2,top+hh*H],[c+hw*H/2,top+hh*H]],np.int32)
    cv2.fillPoly(im,[head],1.0)
    cv2.rectangle(im,(int(c-sw*H/2),int(top+hh*H)-1),(int(c+sw*H/2),int(bot)),1.0,-1)
    return im
def _tmpls():
    T=[]
    for hw in (0.7,0.9):
        for sw in (0.22,0.34):
            for hh in (0.4,0.55):
                a=_arrow(hw,sw,hh)
                for d,k in (('U',0),('L',1),('R',3)):
                    T.append((d,np.rot90(a,k).copy()))
    for r in (0.38,0.45):
        im=np.zeros((80,80),np.float32); cv2.circle(im,(40,40),int(r*80),1.0,-1); T.append(('O',im))
    out=[]
    for d,im in T:
        for bl in (2,5):
            v=cv2.resize(cv2.GaussianBlur(im,(0,0),bl),(S,S),interpolation=cv2.INTER_AREA).ravel()
            v=v-v.mean(); v/=np.sqrt((v*v).mean())+1e-6; out.append((d,v))
    return out
TM=_tmpls()
def chan(reg,col):
    f=reg.astype(np.float32); B,G,R=f[...,0],f[...,1],f[...,2]
    if col=='R': return R-0.5*(G+B)
    if col=='G': return G-0.5*R
    return 0.5*(R+G)-B
def shape(img,box,col):
    """-> (hinh 'O'/'U'/'L'/'R', diem, chenh) tren kenh mau cua den"""
    x1,y1,x2,y2=box; bw,bh=x2-x1,y2-y1
    reg=img[max(0,y1):y2,max(0,x1):x2]
    if reg.size==0: return None
    k=max(1,int(round(48/max(4,min(bw,bh)))))
    reg=cv2.resize(reg,None,fx=k,fy=k,interpolation=cv2.INTER_CUBIC)
    c=np.clip(chan(reg,col),0,None)
    if c.max()<40: return None
    m=(c>=0.45*c.max()).astype(np.uint8)
    n,lab,st,_=cv2.connectedComponentsWithStats(m)
    if n<2: return None
    i=1+int(np.argmax(st[1:,4])); cx,cy,cw,ch,a=st[i]
    s=int(max(cw,ch)*1.25)+2; mx=cx+cw//2; my=cy+ch//2
    P=np.pad(c,s); q=P[my-s//2+s:my-s//2+s+s, mx-s//2+s:mx-s//2+s+s]
    if q.shape[0]<4 or q.shape[1]<4: return None
    v=cv2.resize(q,(S,S),interpolation=cv2.INTER_AREA).ravel(); v=v-v.mean(); sd=np.sqrt((v*v).mean())
    if sd<1e-6: return None
    v/=sd
    best={}
    for d,t in TM:
        sc=float(t@v)/len(v)
        if sc>best.get(d,-9): best[d]=sc
    o=sorted(best.items(),key=lambda x:-x[1])
    return o[0][0],round(o[0][1],3),round(o[0][1]-o[1][1],3)
