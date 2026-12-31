"""What matters when a negative is scanned? A colour chart on four films, scanned with other colour spaces, wavelengths, widths and contrasts, against its true colours. Results in results/evidence/scan.txt"""
import os, sys, numpy as np; sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "film")); import films,maker as m,spectral as sp,stock as st,punch
R={i:r for i,_,r in films.all()}; X=sp.lab2xyz(sp.CHECKER)/.184; true=sp.CHECKER; S2P=np.array([[.8224621,.177538,0],[.0331941,.9668058,0],[.0170827,.0723974,.9105199]]); LUMA=m.LUMA
def scan(f,bands=(645,540,450),width=20.,slope=1.4,top=2.2,space='p3',common=False):
    band=np.stack([m.bell(c,width) for c in bands],1); T=band*(10**-f['base'])[:,None]; T/=T.sum(0); dens=lambda D:-np.log10(np.maximum(np.exp(-np.log(10)*(np.asarray(D,float)@f['dye'].T))@T,1e-9)); grey=lambda e:dens(np.stack([np.interp(e,m.GRID,f['D'][:,i]) for i in range(f['n'])],-1)); d0=grey(np.array([0.]))[0]; lo,hi=grey(np.array([-.45,.45])); g=(hi-lo)/.9
    if common: g=np.full(3,g[1])
    mid=.184; k=slope/(-np.log10(mid)*(1+np.log10(mid)/top)); c=np.log(top/-np.log10(mid)-1); out=lambda x:10**-(top/(1+np.exp(k*x+c))); M=S2P if space=='srgb' else np.eye(3); q=dict(f); base=out((dens(np.zeros((1,f['n'])))-d0)/g)[0]@M.T@LUMA; q['paper_at']=lambda D:(dens(D)-d0)/g; q['screen']=lambda x:st.encode(st.soft_gamut((out(x)@M.T-base)/(1-base))); return q
def judge(q):
    L=punch.lab(m.develop(np.maximum(X@q['xyz2exp'].T,1e-6),q)); c=lambda a:np.hypot(a[:,1],a[:,2]); s=c(true)>15; dh=np.abs((np.degrees(np.arctan2(L[:,2],L[:,1])-np.arctan2(true[:,2],true[:,1]))+180)%360-180)[s]; g=L[18:]; return 'hue off %4.1f  chroma x%.2f  greys %4.1f  L of greys %s'%(dh.mean(),(c(L)[s]/c(true)[s]).mean(),c(g).max(),g[:,0].round(0).astype(int).tolist())
if __name__=='__main__':
    for i in ('fuji200','day250','cine500','fuji400h'):
        f=m.build(R[i]); print(i); print('   printed now          ',judge(f))
        for n,k in (('P3',{}),('sRGB',dict(space='srgb')),('sRGB bands 640 540 440',dict(space='srgb',bands=(640,540,440))),('sRGB bands 660 550 460',dict(space='srgb',bands=(660,550,460))),('sRGB 40 nm wide',dict(space='srgb',width=40.)),('sRGB one steepness',dict(space='srgb',common=True)),('sRGB slope 1.2',dict(space='srgb',slope=1.2)),('sRGB slope 1.6',dict(space='srgb',slope=1.6))): print('   %-22s'%n,judge(scan(f,**k)))
