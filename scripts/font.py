import sys
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer
from fontTools import subset
src,dst,lo,hi=sys.argv[1],sys.argv[2],float(sys.argv[3]),float(sys.argv[4])
f=TTFont(src); print({a.axisTag:(a.minValue,a.defaultValue,a.maxValue) for a in f['fvar'].axes}, len(f.getGlyphOrder()), f['name'].getDebugName(1))
han=set()
for a in range(0xB0,0xC9):
    for b in range(0xA1,0xFF):
        try: han.add(ord(bytes([a,b]).decode('euc_kr')))
        except Exception: pass
u=han|set(range(0x20,0x7F))|set(range(0xA0,0x100))|{0x2013,0x2014,0x2018,0x2019,0x201C,0x201D,0x2026,0x2022,0x00B7,0x2190,0x2191,0x2192,0x2193,0x2212,0x00D7,0x2713,0x3000,0x3001,0x3002}|set(range(0x3131,0x3164))
o=subset.Options(); o.hinting=False; o.layout_features=['kern','tnum','calt','ccmp','locl','mark','mkmk','case']; o.name_IDs=[0,1,2,3,4,5,6,13,14]; o.notdef_outline=True; o.drop_tables+=['DSIG']
s=subset.Subsetter(o); s.populate(unicodes=u); s.subset(f); f.save('tmp.ttf'); f=TTFont('tmp.ttf')
f=instancer.instantiateVariableFont(f,{'wght':(lo,max(lo,400),hi)} if lo!=hi else {'wght':lo})
for r in list(f['name'].names):
    if r.nameID in (1,3,4,6,16,25): f['name'].setName('Haru Sans' if r.nameID!=6 else 'HaruSans',r.nameID,r.platformID,r.platEncID,r.langID)
f.save(dst); print(len(han),'hangul',dst)
