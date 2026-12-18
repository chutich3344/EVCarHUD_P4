import json,sys
d=json.load(open(sys.argv[1])); o=open(sys.argv[2],'w')
o.write(f"{d['w']} {d['h']} {d['f']} {d['pitch']} {d['yaw']}\n")
for s in d['steps']:
    t=s['t']
    if 'op' in s:
        p=s['op']; v=[p['leadProb'],p['leadX'],p['leadY'],p['leadV'],p['poseVx'],p['poseRz'],p['desireL'],p['desireR'],1 if p['plan'] else 0]+p['laneProb']
        for k in ('laneY','laneZ','laneStd','edgeY','edgeZ','edgeStd'):
            for a in p[k]: v+=a
        if p['plan']: v+=p['plan'][0]+p['plan'][1]+p['plan'][2]
        o.write('O %s %s\n'%(t,' '.join(str(x) for x in v)))
    if 'det' in s:
        ds=s['det']; o.write('D %s %d %s\n'%(t,len(ds),' '.join(' '.join(str(x) for x in b) for b in ds)))
