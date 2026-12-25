import numpy as np,sys
S=sys.argv[1]
for n in 'niklas thaloundeskmtg macmarcostationary macmarcomoving kirland tacomanarrows'.split():
    m=np.load(f'{S}/work/{n}/mesh.npy')[:,:,:2]*[1,.75]; g=np.zeros((len(m),2))
    for a,b,i in ((33,133,468),(362,263,473)):
        u=m[:,b]-m[:,a]; d=m[:,i]-(m[:,a]+m[:,b])/2; l=(u**2).sum(1); g[:,0]+=(d*u).sum(1)/l/2; g[:,1]+=(-d[:,0]*u[:,1]+d[:,1]*u[:,0])/l/2
    g.astype('<f4').tofile(f'{S}/work/{n}/gaze.f32'); print(n,np.nanpercentile(g,[5,50,95],0).round(2).tolist())
