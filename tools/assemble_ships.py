"""Puts ships that consist of several sections together, so that the preview can show how all of it explodes. Needs a few seconds.
Usage: python tools/assemble_ships.py [part of a name]     lists the modular ships of the game and of all installed mods
Writes build/ships.tsv for the preview: boom:whole/uaf_supercap_nvi_core:strip:ours
A ship and its sections die within one hit, and each of them has an explosion of its own. The game counts most sections as frigates."""
import re,glob,math,os,struct,sys
MOD=os.path.dirname(os.path.dirname(os.path.abspath(__file__))).replace("\\","/")
MODS=os.path.dirname(MOD)+"/"; CORE=os.path.dirname(os.path.dirname(MOD))+"/starsector-core/"
K={"FIGHTER":26.25,"FRIGATE":60,"DESTROYER":90,"CRUISER":90,"CAPITAL_SHIP":102}
def read(f): return re.sub(r'(?m)#[^\n"]*$','',open(f,encoding='utf8',errors='replace').read())
def png(p):
    try:
        b=open(p,'rb').read(24); return struct.unpack('>II',b[16:24])
    except OSError: return None
def nums(s): return [float(x) for x in re.findall(r'-?\d*\.?\d+(?:[eE]-?\d+)?',s)]
def one(t,k,d=None):
    m=re.search(r'"'+k+r'"\s*:\s*(-?[0-9.]+)',t); return float(m.group(1)) if m else d
hulls,skins,variants={}, {}, {}
roots=[CORE]+[d.replace("\\","/")+"/" for d in glob.glob(MODS+"*") if os.path.isdir(d)]
for root in roots:
    name="core" if root==CORE else os.path.basename(root[:-1])
    for f in glob.glob(root+"data/hulls/**/*.ship",recursive=True):
        t=read(f); m=re.search(r'"hullId"\s*:\s*"([^"]+)"',t)
        if not m: continue
        size=re.search(r'"hullSize"\s*:\s*"(\w+)"',t); sp=re.search(r'"spriteName"\s*:\s*"([^"]+)"',t)
        b=re.search(r'"bounds"\s*:\s*\[([^\]]*)\]',t); c=re.search(r'"center"\s*:\s*\[([^\]]*)\]',t); a=re.search(r'"moduleAnchor"\s*:\s*\[([^\]]*)\]',t)
        slots={}
        for w in re.finditer(r'\{[^{}]*\}',t):
            w=w.group(0)
            if '"STATION_MODULE"' in w:
                i=re.search(r'"id"\s*:\s*"([^"]+)"',w); l=re.search(r'"locations"\s*:\s*\[([^\]]*)\]',w)
                if i and l: slots[i.group(1)]=(nums(l.group(1))[:2],one(w,"angle",0))
        wh=(png(root+sp.group(1)) or png(CORE+sp.group(1))) if sp else None
        p=nums(b.group(1)) if b else []
        hulls.setdefault((name,m.group(1)),dict(mod=name,id=m.group(1),size=size.group(1) if size else "FRIGATE",r=one(t,"collisionRadius",0),wh=wh,
            bounds=list(zip(p[0::2],p[1::2])),slots=slots,center=nums(c.group(1)) if c else None,anchor=nums(a.group(1)) if a else None,sprite=root+sp.group(1) if sp and png(root+sp.group(1)) else CORE+(sp.group(1) if sp else "")))
    for f in glob.glob(root+"data/hulls/**/*.skin",recursive=True):
        t=read(f); m=re.search(r'"skinHullId"\s*:\s*"([^"]+)"',t); b=re.search(r'"baseHullId"\s*:\s*"([^"]+)"',t)
        if m and b: skins[(name,m.group(1))]=b.group(1)
    for f in glob.glob(root+"data/variants/**/*.variant",recursive=True):
        t=read(f); h=re.search(r'"hullId"\s*:\s*"([^"]+)"',t); i=re.search(r'"variantId"\s*:\s*"([^"]+)"',t)
        if not h: continue
        mods={}
        m=re.search(r'"modules"\s*:\s*(\[[^\]]*\]|\{[^}]*\})',t)
        if m: mods=dict(re.findall(r'"([^"]+)"\s*:\s*"([^"]+)"',m.group(1)))
        variants[(name,i.group(1) if i else os.path.basename(f)[:-8])]=dict(mod=name,hull=h.group(1),modules=mods)
def hull(mod,i,depth=0):
    for m in (mod,"core"):
        if (m,i) in hulls: return hulls[(m,i)]
        if (m,i) in skins and depth<3: return hull(m,skins[(m,i)],depth+1)
    for (m,k),h in hulls.items():
        if k==i: return h
def variant(mod,i):
    return variants.get((mod,i)) or variants.get(("core",i)) or next((v for (m,k),v in variants.items() if k==i),None)
def turn(x,y,deg):
    c,s=math.cos(math.radians(deg)),math.sin(math.radians(deg)); return x*c-y*s,x*s+y*c
def boxed(h): # outline of what can be seen, x forward, y left
    if h["wh"] and h["center"]:
        w,l=h["wh"]; cx,cy=h["center"][:2]
        return [(-cy,cx),(l-cy,cx),(l-cy,cx-w),(-cy,cx-w)]
    return h["bounds"]
def assembled(mod,v):
    core=hull(mod,v["hull"]); parts=[(core,0,0,0)]
    if not core: return None
    for slot,var in v["modules"].items():
        mv=variant(mod,var); mh=hull(mod,mv["hull"]) if mv else None
        if not mh or slot not in core["slots"]: continue
        (x,y),ang=core["slots"][slot]
        ax,ay=(mh["anchor"] or [0,0])[:2]
        dx,dy=turn(ax,ay,ang); parts.append((mh,x-dx,y-dy,ang))
    return parts
def S(h): return math.sqrt(h["r"])*K.get(h["size"],60)
def span(parts):
    pts=[]
    for h,x,y,a in parts:
        for p in boxed(h) or h["bounds"]:
            q=turn(p[0],p[1],a); pts.append((x+q[0],y+q[1]))
    xs,ys=[p[0] for p in pts],[p[1] for p in pts]
    return min(xs),max(xs),min(ys),max(ys)
if __name__=="__main__":
    best={}
    for (mod,i),v in variants.items():
        parts=assembled(mod,v) if v["modules"] else None
        if parts and len(parts)>len(best.get((mod,parts[0][0]["id"]),[0])) and all(p[0]["wh"] and p[0]["center"] for p in parts):
            best[(mod,parts[0][0]["id"])]=parts
    ships,rows={},[] # of ships that two mods have only one, the game's or the last: those are often two versions of a mod
    for (mod,i),parts in best.items():
        if i in ships and ("core",i) in best: continue
        lines=ships[i]=[]
        for h,x,y,a in parts:
            (w,l),(cx,cy)=h["wh"],h["center"][:2]
            dx,dy=turn(l/2-cy,cx-w/2,a) # from its centre to the middle of its picture
            lines.append("\t".join([i,h["sprite"],h["size"],*("%.1f"%n for n in (w,l,h["r"],-y,x,-y-dy,x+dx,a,cx,cy)),",".join("%g"%n for p in h["bounds"] for n in p) or " "])) # bow up
        a,c=span(parts),span(parts[:1]); L=max(a[1]-a[0],a[3]-a[2])
        rows.append((S(parts[0][0])/L,i,mod,S(parts[0][0]),max(c[1]-c[0],c[3]-c[2]),L,len(parts)-1))
    os.makedirs(MOD+"/build",exist_ok=True)
    open(MOD+"/build/ships.tsv","w",encoding="utf8").write("\n".join(n for lines in ships.values() for n in lines))
    for r in sorted(rows):
        if len(sys.argv)<2 or sys.argv[1].lower() in (r[1]+r[2]).lower():
            print("%-36s %-24s fireball of the main section %4d, that section %4d long, whole ship %4d, %2d more sections"%(r[1],r[2][:24],*r[3:]))
