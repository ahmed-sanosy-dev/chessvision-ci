"""Train the piece-type classifier from the three start-position screenshots.

Only the start positions are used: their contents are known exactly, so every cell is a labelled sample.
The match frames and the v2 frames are never touched here - they are the test set.
"""
import numpy as np
from PIL import Image
import json, sys

DIM = 32
TYPES = ['K','Q','R','B','N','P']
THEMES = [
    ('/downloads/image-279a0b40.jpg', 54, 223, 467),
    ('/downloads/image-15676af0.jpg', 20.201477, 22.291233, 1065.9418),
    ('/downloads/image-d990b5b6.jpg', 14.781006, 19.051596, 1065.9384),
]
START = 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR'

def board(fen):
    grid={}
    for r,row in enumerate(fen.split()[0].split('/')):
        f=0
        for ch in row:
            if ch.isdigit(): f+=int(ch)
            else: grid[(r,f)]=ch; f+=1
    return grid

def cell_img(im, x0, y0, side, sq):
    r,c = divmod(sq,8); cs = side/8.0
    box = (int(x0+c*cs), int(y0+r*cs), int(x0+(c+1)*cs), int(y0+(r+1)*cs))
    return im.crop(box)

def square_colour(patch):
    a=np.asarray(patch, dtype=np.float32); n=a.shape[0]; s=max(2,n//8)
    corners=np.concatenate([a[:s,:s].ravel(), a[:s,-s:].ravel(), a[-s:,:s].ravel(), a[-s:,-s:].ravel()])
    return float(np.median(corners))

def descriptor(patch):
    a = np.asarray(patch, dtype=np.float32)
    bg = square_colour(patch)
    contrast = max(6.0, abs(bg - np.median(a)) * 1.2)
    mask = np.abs(a - bg) > max(6.0, contrast*0.25)
    if mask.sum() < 12: return np.zeros((DIM,DIM), np.float32)
    ys, xs = np.where(mask)
    y0,y1,x0,x1 = ys.min(), ys.max(), xs.min(), xs.max()
    # crop to the piece box and resample to DIM x DIM, keeping the ink, not the background
    sub = (a[y0:y1+1, x0:x1+1] - bg)
    h,w = sub.shape
    yi = (np.arange(DIM)*h/DIM).astype(int).clip(0,h-1)
    xi = (np.arange(DIM)*w/DIM).astype(int).clip(0,w-1)
    out = sub[np.ix_(yi, xi)]
    # keep the aspect ratio: pad the shorter side with zeros
    if h > w:
        pad = (DIM - max(1,int(round(DIM*w/h))))//2
        if pad>0: out = np.pad(out, ((0,0),(pad,DIM-out.shape[1]-pad)))
    elif w > h:
        pad = (DIM - max(1,int(round(DIM*h/w))))//2
        if pad>0: out = np.pad(out, ((pad,DIM-out.shape[0]-pad),(0,0)))
    out = out[:DIM,:DIM]
    if out.shape != (DIM,DIM):
        fixed = np.zeros((DIM,DIM), np.float32); fixed[:out.shape[0],:out.shape[1]] = out; out = fixed
    out = out / (np.abs(out).max() + 1e-6)
    return out.astype(np.float32)

samples=[]; labels=[]
for path,x,y,side in THEMES:
    im = Image.open(path).convert('L')
    truth = board(START)
    for sq in range(64):
        ch = truth.get((sq//8, sq%8))
        if not ch: continue
        patch = cell_img(im, x, y, side, sq)
        d = descriptor(patch)
        if d.max() == 0: continue
        samples.append(d); labels.append(TYPES.index(ch.upper()))
X = np.array(samples); y = np.array(labels)
print('base samples', X.shape, 'classes', np.bincount(y, minlength=6))

# augmentation: shift, scale, brightness, noise - the same piece, more ways of seeing it
rng = np.random.default_rng(7)
def augment(img):
    out=[]
    for _ in range(60):
        s = rng.uniform(0.9,1.1); dx,dy = rng.uniform(-2,2,2)
        h,w = img.shape
        ys = (np.arange(DIM)/s + dy).astype(int).clip(0,h-1)
        xs = (np.arange(DIM)/s + dx).astype(int).clip(0,w-1)
        a = img[np.ix_(ys,xs)] * rng.uniform(0.85,1.15) + rng.normal(0,0.03,(DIM,DIM))
        out.append(a.astype(np.float32))
    return out
Xa=[]; ya=[]
for i in range(len(X)):
    for a in augment(X[i]):
        Xa.append(a); ya.append(y[i])
Xa=np.array(Xa); ya=np.array(ya)
print('augmented', Xa.shape)

# one hidden layer, trained with Adam - small enough to ship as plain weights
rng2=np.random.default_rng(11)
F=DIM*DIM; H=64; C=6
W1=(rng2.normal(0, np.sqrt(2/F), (F,H))).astype(np.float32); b1=np.zeros(H,np.float32)
W2=(rng2.normal(0, np.sqrt(2/H), (H,C))).astype(np.float32); b2=np.zeros(C,np.float32)
params=[W1,b1,W2,b2]; m=[np.zeros_like(p) for p in params]; v=[np.zeros_like(p) for p in params]
lr=3e-3; beta1,beta2,eps=0.9,0.999,1e-8
Xf=Xa.reshape(len(Xa),-1)
perm=rng2.permutation(len(Xf)); Xf=Xf[perm]; yf=ya[perm]
bs=64
for epoch in range(12):
    tot=0; corr=0
    for i in range(0,len(Xf)-bs,bs):
        xb=Xf[i:i+bs]; yb=yf[i:i+bs]
        z1=xb@W1+b1; h=np.maximum(z1,0)
        z2=h@W2+b2
        z2-=z2.max(axis=1,keepdims=True)
        p=np.exp(z2); p/=p.sum(axis=1,keepdims=True)
        corr += (p.argmax(1)==yb).sum(); tot += len(yb)
        g=p.copy(); g[np.arange(len(yb)),yb]-=1; g/=len(yb)
        gW2=h.T@g; gb2=g.sum(0); gh=g@W2.T; gh[z1<=0]=0
        gW1=xb.T@gh; gb1=gh.sum(0)
        grads=[gW1,gb1,gW2,gb2]
        for k in range(4):
            m[k]=beta1*m[k]+(1-beta1)*grads[k]; v[k]=beta2*v[k]+(1-beta2)*grads[k]**2
            params[k]-=lr*(m[k]/(1-beta1**(epoch+1)))/(np.sqrt(v[k]/(1-beta2**(epoch+1)))+eps)
    print(f'epoch {epoch} train acc {corr/tot:.3f}')
np.savez('/home/sandbox/projects/ChessVisionAI/ml/model.npz', W1=W1,b1=b1,W2=W2,b2=b2)
print('saved')
