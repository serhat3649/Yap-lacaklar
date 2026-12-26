import numpy as np,struct,subprocess,sys,os
from math import *
V=lambda *a:np.array(a,float)
def nz(a):return a/np.linalg.norm(a)
def lin(h):h=h.lstrip('#');return [(int(h[i:i+2],16)/255)**2.2 for i in(0,2,4)]
SKIN=lin('c98f6b');SHIRT=lin('2b3440');SHORT=lin('20242b');SHOE=lin('e9ebee');SOLE=lin('8a929c');HAIR=lin('2a1c14');HOT=lin('e23a22')
STEEL=lin('b9c0c8');FRAME=lin('3a4350');PAD=lin('16181c');PLATE=lin('4a5058');GRIP=lin('101214');YEL=lin('f0a020');EYE=lin('15100d')
class S:
    def __init__(s):s.p=[]
    def cone(s,a,b,r1,r2,c,g=0,sp=.25,k=2.):
        if np.linalg.norm(b-a)<abs(r1-r2)+.02:b=a+nz(V(0,1,.01))*(abs(r1-r2)+.05)
        s.p.append([0,g,*a,*b,0,0,0,r1,r2,0,0,*c,sp,k])
    def ell(s,a,u,f,r,c,g=0,sp=.25,k=2.):s.p.append([1,g,*a,*u,*f,*r,0,*c,sp,k])
    def box(s,a,u,f,h,c,rd=.6,sp=.3):s.p.append([2,0,*a,*u,*f,*h,rd,*c,sp,1])
X=V(1,0,0);Y=V(0,1,0);Z=V(0,0,1)
def d2(a):a=radians(a);return V(cos(a),sin(a),0)
def ik(s,t,l1,l2,pole):
    d=t-s;L=min(np.linalg.norm(d),l1+l2-.05);u=nz(d);al=(l1*l1-l2*l2+L*L)/(2*L);h=sqrt(max(l1*l1-al*al,0));p=pole-u*np.dot(pole,u);p=nz(p) if np.linalg.norm(p)>1e-6 else Y
    return s+u*al+p*h,s+u*L
def mix(a,b,t):return [x+(y-x)*t for x,y in zip(a,b)]
UA,FA,TH,SH,TO=14.5,12.5,20,20,25
def body(s,H,lean,arms,legs,hot,curl=0):
    """arms/legs: [sağ(+z), sol(-z)] (dirsek,bilek)/(diz,bilek,ayak yönü)"""
    hc=lambda n,c:mix(c,HOT,.62) if n in hot else c
    u=V(sin(radians(lean)),cos(radians(lean)),0);u2=V(sin(radians(lean+curl)),cos(radians(lean+curl)),0)
    f=V(u[1],-u[0],0);f2=V(u2[1],-u2[0],0)
    mid=H+u*12;Sm=mid+u2*13
    s.ell(H+u*1.5,u,f,(5.6,4.9,7.3),SHORT,1,.1,3)
    for z in(1,-1):s.ell(H-f*2.2+Z*z*3.6-u*1.2,u,f,(4.6,3.8,3.8),hc('glute',SHORT),1,.1,2)
    s.ell(H+u*8,u,f,(7,4.1,6.2),SHIRT,1,.1,4)
    s.ell(mid+u2*4.5,u2,f2,(8.6,5.1,7.9),SHIRT,1,.1,4)
    s.ell(Sm-u2*2,u2,f2,(3.6,4.0,8.6),SHIRT,1,.1,3)
    s.ell(H+u*8+f*2.6,u,f,(6.5,2.2,3.9),hc('abs',SHIRT),1,.1,2)
    s.ell(H+u*7-f*2.4,u,f,(7,2.2,3.6),hc('low',SHIRT),1,.1,2)
    for z in(1,-1):
        s.ell(mid+u2*7.4+f2*3.1+Z*z*3.8,u2,f2,(3.6,2.6,4.6),hc('chest',SHIRT),1,.1,1.6)
        s.ell(mid+u2*4-f2*2.4+Z*z*5.0,nz(u2+Z*z*.22),f2,(7,2.8,3.3),hc('back',SHIRT),1,.1,2)
        s.cone(Sm+u2*3.2+Z*z*1.5-f2*.8,Sm+Z*z*7,1.9,2.0,SKIN,1,.25,2.5)
    hd=u2 if curl else nz(u2*.75+Y*.25*(1 if abs(u2[1])>.5 else 0)+u2*.0001)
    hf=V(hd[1],-hd[0],0);N=Sm+u2*1.5-f2*.5;C=Sm+hd*10.4+hf*1.0
    s.cone(N,C-hd*2,2.7,2.5,SKIN,1,.25,2)
    s.ell(C+hd*.6-hf*.4,hd,hf,(5.3,4.9,4.1),SKIN,6,.25,1.5);s.ell(C-hd*3+hf*1.3,hd,hf,(2.9,3.1,2.9),SKIN,6,.25,2.5)
    s.cone(C+hf*4.3+hd*.3,C+hf*5.1-hd*1.3,.45,.75,SKIN,6,.25,1)
    s.ell(C-hd*3.1+hf*4.2,hd,hf,(.28,.45,1.15),lin('9c5a48'),6,.2,.3)
    for z in(1,-1):
        s.ell(C-hf*.3-hd*.6+Z*z*4.1,hd,hf,(1.35,.9,.5),SKIN,6,.2,.5)
        s.ell(C+hf*3.85+hd*.3+Z*z*1.55,hd,hf,(.42,.42,.62),EYE,6,.8,.2)
        s.cone(C+hf*4.2+hd*1.5+Z*z*.8,C+hf*3.7+hd*1.6+Z*z*2.4,.28,.22,HAIR,6,.1,.3)
    s.ell(C+hd*1.9-hf*1.2,nz(hd-hf*.25),nz(hf+hd*.25),(4.95,5.25,4.75),HAIR,7,.15,1)
    for i,z in enumerate((1,-1)):
        A=Sm+Z*z*8.7-u2*.6;E,W=arms[i];g=2+i
        s.ell(A,nz(A-E),nz(np.cross(nz(A-E),Z)+1e-6),(3.7,3.2,3.1),hc('delt',SKIN),g,.3,2)
        s.cone(A,E,2.5,1.75,SKIN,g,.3,2)
        ax=nz(E-A);bend=nz(W-E);fr=bend-ax*np.dot(bend,ax);fr=nz(fr) if np.linalg.norm(fr)>.12 else nz(f2-ax*np.dot(f2,ax)+1e-4)
        s.ell(A+ax*7.8+fr*.95,ax,fr,(4.6,1.75,1.75),hc('bi',SKIN),g,.3,1.5);s.ell(A+ax*6.8-fr*.95,ax,fr,(5,1.8,1.9),hc('tri',SKIN),g,.3,1.5)
        s.cone(E,E+bend*4.5,1.75,2.0,SKIN,g,.3,1.5);s.cone(E+bend*4.5,W,2.0,1.15,SKIN,g,.3,1.5)
        pf=nz(np.cross(bend,Z)+V(1e-4,1e-4,0));s.ell(W+bend*2.2,bend,pf,(2.1,1.35,1.7),SKIN,g,.3,1.2);s.cone(W+bend*1.6+pf*1.2-Z*z*.6,W+bend*3.4+pf*1.5-Z*z*.2,.6,.5,SKIN,g,.3,.7)
        K,F,fd=legs[i];g=4+i;B=H+Z*z*4.4;ax=nz(K-B);sh=nz(F-K)
        fr=ax-sh;fr=fr-ax*np.dot(fr,ax);fr=nz(fr) if np.linalg.norm(fr)>.15 else nz(f-ax*np.dot(f,ax)+1e-4)
        s.cone(B,K,4.2,2.6,SKIN,g,.25,2)
        s.cone(B,B+ax*12,5.2,4.75,SHORT,g,.08,.5)
        q='quad' in hot;s.ell(B+ax*11+fr*(2.5 if q else 1.3),ax,fr,(8.2,3.0,3.4) if q else (7.2,2.7,3.1),hc('quad',SKIN),g,.25,1.5);q='ham' in hot;s.ell(B+ax*10.5-fr*(2.6 if q else 1.3),ax,fr,(8,3,3.3) if q else (7.5,2.5,2.9),hc('ham',SKIN),g,.25,1.5)
        s.ell(B+ax*9+Z*z*2.4,ax,Z,(6.5,2.0,3),hc('out',SHORT),g,.1,1.2);s.ell(B+ax*9-Z*z*2.3,ax,Z,(6.5,2.0,3),hc('inn',SHORT),g,.1,1.2)
        s.ell(K+fr*.7,ax,fr,(2.3,2.0,2.2),SKIN,g,.25,1.5)
        s.cone(K,F,2.4,1.45,SKIN,g,.25,2);bk=ax-sh;bk=-(fr-sh*np.dot(fr,sh));bk=nz(bk)if np.linalg.norm(bk)>.1 else -f
        s.ell(K+sh*6.5+bk*1.1,sh,bk,(5.6,2.0,2.4),hc('calf',SKIN),g,.25,1.5)
        s.cone(F-sh*2.2,F,1.75,1.7,SHOE,g,.1,.5)
        fd=nz(fd);un=nz(sh-fd*np.dot(sh,fd));hl=F-fd*1.4+un*1.9
        s.ell(F+fd*.2+un*.6,fd,un,(3,1.9,1.9),SHOE,g,.2,1.2);s.ell(F+fd*3.8+un*1.7,fd,un,(4.2,1.45,2.05),SHOE,g,.2,2)
        s.box(F+fd*2.3+un*2.75,fd,un,(5.2,.55,1.95),SOLE,.55,.1)
    return Sm,u2,f2
def both(fn):return [fn(1),fn(-1)]
SIT=lambda H,x=20,z=7:both(lambda s:(*ik(H+Z*s*4.4,V(H[0]+x,4,s*z),TH,SH,V(1,1,s*.1)),X))
def seat(s,H,lean=-5,back=True,h=None):
    t=H[1]-5.3
    s.box(V(H[0]+4,t-1.3,0),X,Y,(9.5,1.5,8),PAD,1.2,.35);s.box(V(H[0]+3,t/2-1,0),X,Y,(1.6,t/2-1,1.8),FRAME,.4,.5);s.box(V(H[0]+2,1,0),X,Y,(13,1,2),FRAME,.4,.5);s.box(V(H[0]-8,1,0),X,Y,(2,1,11),FRAME,.4,.5)
    if back:
        u=V(sin(radians(lean)),cos(radians(lean)),0);f=V(u[1],-u[0],0);s.box(H+u*15-f*6.6,u,f,(13,1.4,7),PAD,1.2,.35);s.box(H+u*9-f*9.2,u,f,(16,1.2,1.8),FRAME,.4,.5)
def stack(s,x,z,t,h=52,travel=14):
    for q in(-1,1):s.cone(V(x,1,z+q*3.5),V(x,h,z+q*3.5),.55,.55,STEEL,0,.9)
    for q in(-1,1):s.box(V(x+q*0,h/2,z+q*8.2),Y,X,(h/2,2.2,1),FRAME,.4,.5)
    s.box(V(x,h,z),X,Y,(2.6,1.3,9.2),FRAME,.4,.5);s.box(V(x,1,z),X,Y,(5,1,9.2),FRAME,.4,.5)
    for i in range(9):
        up=i>=5;y=4+i*2.7+(t*travel if up else 0);s.box(V(x,y,z),X,Y,(3.4,1.2,6.6),PLATE,.3,.6)
    s.cone(V(x,4+8*2.7+t*travel,z),V(x,h,z),.25,.25,STEEL,0,.9);s.box(V(x+3.5,4+5*2.7+t*travel,z),X,Y,(.5,.35,1.6),YEL,.2,.5)
def bar(s,a,b,r=.75,c=STEEL):s.cone(a,b,r,r,c,0,.9)
def grip(s,p,ax=Z,l=3.2):s.cone(p-ax*l,p+ax*l,.95,.95,GRIP,0,.3)
def hand(W,E):return W+nz(W-E)*2.3
def L(a,b,t):return a+(b-a)*t
def mv(name,t):
    s=S();az,el=30,11
    if name=='leg_press':
        H=V(0,21,0);a=d2(18);d=L(25.5,38.6,t);u=V(sin(radians(-42)),cos(radians(-42)),0)
        lg=both(lambda q:(*ik(H+Z*q*4.4,H+a*d+Z*q*6.5,TH,SH,V(-.3,1,q*.15)),d2(108)))
        ar=both(lambda q:ik(H+u*24.4+Z*q*8.7,V(1,19,q*11.5),UA,FA,V(-1,-.3,q)))
        body(s,H,-42,ar,lg,{'quad','glute'});seat(s,H,-42)
        c=H+a*(d+4.4);n=d2(108);s.box(c,n,a,(12,.9,13),PLATE,.5,.6);s.box(c+a*2,n,a,(3,1.6,14),FRAME,.4,.5);e=c+a*3
        bar(s,V(16,8,-15),V(66,24.2,-15),1.1);bar(s,V(16,8,15),V(66,24.2,15),1.1);s.box(V(64,12,0),Y,X,(12,1.5,16),FRAME,.4,.5);s.box(e-n*7,a,n,(3,2.2,16),FRAME,.5,.5)
        for q in(1,-1):grip(s,hand(ar[(1-q)//2][1],ar[(1-q)//2][0]),X)
        stack(s,-14,-27,t);az=24
    elif name in('chest_press','shoulder_press','lat_pulldown','pec_deck','ab_crunch','back_extension','biceps_curl'):
        H=V(0,26,0);lean={'chest_press':-6,'shoulder_press':-5,'lat_pulldown':L(-4,-13,t),'pec_deck':-5,'ab_crunch':L(-6,26,t),'back_extension':L(38,-14,t),'biceps_curl':13}[name];curl=L(0,24,t) if name=='ab_crunch' else 0
        u=V(sin(radians(lean)),cos(radians(lean)),0);u2=V(sin(radians(lean+curl)),cos(radians(lean+curl)),0);f2=V(u2[1],-u2[0],0);Sm=H+u*12+u2*12.4
        A=lambda q:Sm+Z*q*8.7
        if name=='chest_press':
            ar=both(lambda q:ik(A(q),V(L(7.5,22.5,t),L(45,47,t),q*L(14.5,11.5,t)),UA,FA,V(-.4,-.35,q*1.)));body(s,H,lean,ar,SIT(H),{'chest','tri'})
            for q in(1,-1):
                w=hand(ar[(1-q)//2][1],ar[(1-q)//2][0]);grip(s,w);bar(s,w+Z*q*3.2,V(-8,L(76,78,t)+4,q*19),1);bar(s,V(-10,1,q*19),V(-10,82,q*19),1.3,FRAME)
            bar(s,V(-10,82,-19),V(-10,82,19),1.3,FRAME);az=38
        elif name=='shoulder_press':
            ar=both(lambda q:ik(A(q),V(L(4,1.5,t),L(54,75.8,t),q*L(17.5,11.5,t)),UA,FA,V(.1,-1,q*1.)));body(s,H,lean,ar,SIT(H),{'delt','tri'})
            for q in(1,-1):
                w=hand(ar[(1-q)//2][1],ar[(1-q)//2][0]);grip(s,w);bar(s,w+Z*q*3.2,V(-16,L(52,64,t),q*23),1);bar(s,V(-16,1,q*23),V(-16,70,q*23),1.3,FRAME)
            bar(s,V(-16,70,-23),V(-16,70,23),1.3,FRAME);az=58
        elif name=='lat_pulldown':
            by=L(73,54.5,t);ar=both(lambda q:ik(A(q),V(L(7,6.5,t),by,q*L(17.5,18.5,t)),UA,FA,V(-.45,-1,q*.6)));body(s,H,lean,ar,SIT(H),{'back','bi'})
            w=[hand(b,a) for a,b in ar];bar(s,w[0]+Z*7+V(0,-2,0),w[0]+Z*2,.8);bar(s,w[0]+Z*2,w[1]-Z*2,.8);bar(s,w[1]-Z*2,w[1]-Z*7+V(0,-2,0),.8);m=(w[0]+w[1])/2;bar(s,m,V(8,97,0),.3);bar(s,V(8,99,0),V(-20,99,0),1.5,FRAME);bar(s,V(-20,99,0),V(-20,1,0),1.7,FRAME)
            s.cone(V(13,33.5,-11),V(13,33.5,11),2.3,2.3,PAD,0,.3);bar(s,V(13,33,0),V(13,8,0),.9,FRAME);az=52
        elif name=='pec_deck':
            ps=radians(L(84,-14,t));ar=both(lambda q:ik(A(q),A(q)+V(24.5*cos(ps)+1,-1.5,q*24.5*sin(ps)),UA,FA,V(-.6,-.5,q)));body(s,H,lean,ar,SIT(H),{'chest'})
            for q in(1,-1):
                w=hand(ar[(1-q)//2][1],ar[(1-q)//2][0]);bar(s,w-Y*5,w+Y*4,.95,GRIP);bar(s,w+Y*4,V(w[0],80,w[2]),.8);bar(s,V(w[0],80,w[2]),V(-4,80,q*9),1.1,FRAME)
            bar(s,V(-4,80,-10),V(-4,80,10),1.4,FRAME);bar(s,V(-12,1,0),V(-12,80,0),1.6,FRAME);bar(s,V(-12,80,0),V(-4,80,0),1.4,FRAME);az=58
        elif name=='ab_crunch':
            ar=both(lambda q:ik(A(q),Sm+f2*10+u2*6+Z*q*9,UA,FA,V(.6,-1,q*.4)));body(s,H,lean,ar,SIT(H),{'abs'},curl)
            for q in(1,-1):
                w=hand(ar[(1-q)//2][1],ar[(1-q)//2][0]);bar(s,w-f2*2,w+u2*5,.9,GRIP);bar(s,w+u2*5,V(-10,66,q*14),.9)
            bar(s,V(-10,66,-14),V(-10,66,14),1.3,FRAME);bar(s,V(-10,1,0),V(-10,66,0),1.5,FRAME);s.cone(V(22,11,-10),V(22,11,10),1.9,1.9,PAD,0,.3);az=34
        elif name=='back_extension':
            ar=both(lambda q:ik(A(q),Sm+f2*7-u2*5-Z*q*2,UA,FA,V(.3,-1,q*.9)));body(s,H,lean,ar,SIT(H),{'low','back'})
            p=Sm-u2*3-f2*6.6;s.cone(p-Z*9,p+Z*9,2.5,2.5,PAD,0,.3);bar(s,p-Z*11,p+Z*11,.8)
            for q in(1,-1):bar(s,p+Z*q*11,V(-3,24,q*12),1)
            s.box(V(27,2.5,0),X,Y,(9,1,11),PLATE,.4,.5);az=26
        else:
            ang=L(-32,98,t);ar=both(lambda q:(A(q)+d2(-42)*UA-Z*q*1,A(q)+d2(-42)*UA-Z*q*1+d2(ang)*FA));body(s,H,lean,ar,SIT(H,x=21,z=8),{'bi'})
            c=Sm+d2(-42)*11+d2(-132)*3.6;s.box(c,d2(-42),d2(48),(8,1.4,14),PAD,1.2,.35);bar(s,c-Y*2,V(c[0],1,0),1.5,FRAME)
            for q in(1,-1):
                w=hand(ar[(1-q)//2][1],ar[(1-q)//2][0]);grip(s,w);e=ar[(1-q)//2][0];bar(s,w+Z*q*3.2,V(e[0],e[1],w[2]+q*3.6),.9);bar(s,V(e[0],e[1],w[2]+q*3.6),V(e[0]+1,1,w[2]+q*3.6),1.1,FRAME)
            az=34
        seat(s,H,-5 if name!='ab_crunch' else -6,name not in('biceps_curl','back_extension','lat_pulldown'));stack(s,-20,-29,t)
    elif name in('leg_extension','leg_curl'):
        H=V(0,31,0);u=V(sin(radians(-9)),cos(radians(-9)),0);ang=L(-97,-4,t) if name=='leg_extension' else L(-6,-108,t);lg=both(lambda q:(H+V(20,0,q*5.6),H+V(20,0,q*5.6)+d2(ang)*SH,d2(ang+78)))
        ar=both(lambda q:ik(H+u*24.4+Z*q*8.7,V(3,29,q*11.5),UA,FA,V(-1,0,q*.5)));body(s,H,-9,ar,lg,{'quad'} if name=='leg_extension' else {'ham'});seat(s,H,-9)
        k=H+V(20,0,0);sd=1 if name=='leg_extension' else -1;p=k+d2(ang)*17+d2(ang+90)*3.9*sd;s.cone(p-Z*10,p+Z*10,2.2,2.2,PAD,0,.3)
        for q in(-1,):bar(s,p+Z*q*12,k+Z*q*12,1.1)
        bar(s,p-Z*12,p-Z*9,.9);bar(s,k-Z*12,V(20,1,-12),1.2,FRAME);bar(s,V(20,1,-12),V(2,1,0),1.2,FRAME)
        if name=='leg_curl':
            q=H+V(14,6.4,0);s.cone(q-Z*10,q+Z*10,2.1,2.1,PAD,0,.3);bar(s,q-Z*12,q-Z*12-Y*20,.9)
        for q in(1,-1):grip(s,hand(ar[(1-q)//2][1],ar[(1-q)//2][0]),X)
        stack(s,-16,-29,t);az=28
    elif name=='seated_row':
        H=V(0,21,0);lean=L(16,-6,t);u=V(sin(radians(lean)),cos(radians(lean)),0);Sm=H+u*24.4
        ar=both(lambda q:ik(Sm+Z*q*8.7,V(L(29.5,9.5,t),L(37,33.5,t),q*L(3.2,4.5,t)),UA,FA,V(-1,-.5,q*.45)));lg=both(lambda q:(*ik(H+Z*q*4.4,V(35.5,15.5,q*6.5),TH,SH,V(0,1,q*.1)),d2(80)))
        body(s,H,lean,ar,lg,{'back','bi'});s.box(V(-1,14.2,0),X,Y,(17,1.5,7),PAD,1.2,.35);bar(s,V(-10,13,0),V(-10,1,0),1.5,FRAME);bar(s,V(-12,1.2,0),V(58,1.2,0),1.4,FRAME);s.box(V(40.6,16,0),d2(80),d2(-10),(8,.8,12),PLATE,.4,.6);bar(s,V(41.5,10,0),V(44,1,0),1.4,FRAME)
        w=[hand(b,a) for a,b in ar]
        for q in w:grip(s,q,Y,2.8)
        m=(w[0]+w[1])/2+X*5
        for q in w:bar(s,q+Y*2.8,m,.5);bar(s,q-Y*2.8,m,.5)
        bar(s,m,V(58,31,0),.3);bar(s,V(59,1,0),V(59,60,0),1.7,FRAME);stack(s,64,0,t,60);az=20
    elif name=='triceps_pushdown':
        H=V(0,43,0);lean=9;u=V(sin(radians(lean)),cos(radians(lean)),0);Sm=H+u*24.4;ang=L(32,-76,t)
        ar=both(lambda q:(Sm+Z*q*8.7+d2(-88)*UA,Sm+Z*q*8.7+d2(-88)*UA+nz(d2(ang)-Z*q*.22)*FA));lg=both(lambda q:(*ik(H+Z*q*4.4,V(-1,4,q*6.5),TH,SH,X),V(1,0,q*.2)))
        body(s,H,lean,ar,lg,{'tri'});w=[hand(b,a) for a,b in ar];bar(s,w[0]+Z*3,w[1]-Z*3,.9);m=(w[0]+w[1])/2;bar(s,m,V(23,94,0),.3);bar(s,V(23,96,0),V(38,96,0),1.5,FRAME);stack(s,38,0,t,96);az=26
    elif name=='plank':
        b=.5*sin(t*pi);H=V(-1,14+b,0);Sm=V(23.2,18.3,0);dr=nz(Sm-H);lean=degrees(atan2(dr[0],dr[1]));ar=both(lambda q:(V(23.5,3.2,q*8.7),V(35.5,2.6,q*6)));lg=both(lambda q:(H+Z*q*4.4+nz(V(-40,-8,0))*TH,H+Z*q*4.4+nz(V(-40,-8,0))*39.6,V(.25,-1,0)))
        body(s,H,lean,ar,lg,{'abs'});s.box(V(0,.35,0),X,Y,(48,.35,15),lin('3d6fa3'),.3,.1);az,el=16,13
    elif name in('hip_abduction','hip_adduction'):
        k=t if name=='hip_abduction' else 1-t;ph=radians(L(2,40,k));H=V(0,26,0);u=V(sin(radians(-9)),cos(radians(-9)),0)
        lg=both(lambda q:(H+V(TH*cos(ph),-1,q*(4.4+TH*sin(ph))),H+V(TH*cos(ph)+1,-21.5,q*(5+TH*sin(ph))),V(cos(ph*.7),0,q*sin(ph*.7))))
        ar=both(lambda q:ik(H+u*24.4+Z*q*8.7,V(1,24.5,q*12.5),UA,FA,V(-1,0,q*.6)));body(s,H,-9,ar,lg,{'out','glute'} if name=='hip_abduction' else {'inn'});seat(s,H,-9)
        sg=1 if name=='hip_abduction' else -1
        for i,q in enumerate((1,-1)):
            kn=lg[i][0];o=V(-sin(ph),0,q*cos(ph))*sg;p=kn+o*4.6-V(cos(ph),0,q*sin(ph))*2;s.box(p,Y,nz(o),(4,1.3,5.5),PAD,1.1,.35);p2=V(p[0]+o[0]*1.6,p[1],p[2]+o[2]*1.6);bar(s,p2,V(p2[0],9,p2[2]),1);bar(s,V(p2[0],9,p2[2]),V(4,9,0),1.1,FRAME);grip(s,hand(ar[i][1],ar[i][0]),X)
        stack(s,-18,-29,t);az=60;el=17
    elif name=='calf_raise':
        ay=L(9,16.3,t);ax=L(-1.6,0,t);H=V(ax,ay+39.7,0);u=Y;Sm=H+u*24.4
        lg=both(lambda q:(V(ax+.4,ay+19.9,q*5),V(ax,ay,q*5.4),nz(V(6,8.5+2-ay,0))));ar=both(lambda q:ik(Sm+Z*q*8.7,Sm+V(12,-1,q*9.5),UA,FA,V(0,-1,q*.4)));body(s,H,0,ar,lg,{'calf'})
        s.box(V(6,3.4,0),X,Y,(5,3.4,14),FRAME,.5,.4)
        for q in(1,-1):
            p=Sm+V(1,4.6,q*7.6);s.box(p,X,Y,(6,1.5,3),PAD,1.2,.35);w=hand(ar[(1-q)//2][1],ar[(1-q)//2][0]);grip(s,w,Y,3);bar(s,w+Y*3,p+X*6,.8);bar(s,p+X*5,V(28,p[1]-2,q*7),1.2,FRAME)
        bar(s,V(28,Sm[1]+2.6,-7),V(28,Sm[1]+2.6,7),1.2,FRAME);stack(s,31,0,t,92,7.5);az=28
    elif name=='goblet_squat':
        H=V(L(0,-14.5,t),L(43.2,22.5,t),0);lean=L(3,30,t);u=V(sin(radians(lean)),cos(radians(lean)),0);f=V(u[1],-u[0],0);Sm=H+u*24.4;c=Sm+f*9.5-u*4
        ar=both(lambda q:ik(Sm+Z*q*8.7,c-Y*3+Z*q*3.2-f*1,UA,FA,V(.1,-1,q*.6)));lg=both(lambda q:(*ik(H+Z*q*4.4,V(0,4,q*8.5),TH,SH,V(1,0,q*.35)),V(1,0,q*.35)))
        body(s,H,lean,ar,lg,{'quad','glute'});bar(s,c-Y*4,c+Y*3,.9);s.cone(c+Y*2.2,c+Y*4.8,4,4,PLATE,0,.4);s.cone(c-Y*7,c-Y*4.6,4,4,PLATE,0,.4);az=34
    elif name=='hip_thrust':
        a=radians(L(33,-1,t));Sm=V(-24,20.5,0);H=Sm+V(24.4*cos(a),-24.4*sin(a),0);dr=nz(Sm-H);lean=degrees(atan2(dr[0],dr[1]));u=dr;f=V(u[1],-u[0],0);b=H+f*7.4+u*2
        lg=both(lambda q:(*ik(H+Z*q*4.4,V(19,4,q*7.5),TH,SH,V(.2,1,q*.1)),V(1,0,q*.15)));ar=both(lambda q:ik(Sm+Z*q*8.7,b+Z*q*13-X*1.8+Y*.6,UA,FA,V(-.6,.1,q)))
        body(s,H,lean,ar,lg,{'glute','ham'});s.cone(b-Z*7,b+Z*7,2,2,PAD,0,.3);bar(s,b-Z*32,b+Z*32,.75)
        for q in(1,-1):
            for i in range(2):
                p=b+Z*q*(23+i*2.2);s.cone(p,p+Z*q*.1,0.1,.1,PLATE);s.p.pop();[s.box(p,d2(g),d2(g+90),(6.8,6.8*.414,.9),PLATE,.4,.5) for g in(0,45,90,135)]
        s.box(V(-27,13.5,0),X,Y,(6,1.8,17),PAD,1.2,.35)
        for q in(1,-1):s.box(V(-27,6,q*12),Y,X,(6,4,1.2),FRAME,.4,.5)
        az=26
    elif name=='dead_bug':
        H=V(0,6,0);Sm=V(-24.4,6,0)
        def arm(q,k):e=Sm+Z*q*8.7+d2(L(90,166,k))*UA;return e,e+d2(L(90,170,k))*FA
        def leg(q,k):e=H+Z*q*4.4+d2(L(90,17,k))*TH;return e,e+d2(L(0,8,k))*SH,d2(L(90,95,k))
        body(s,H,-90,[arm(1,t),arm(-1,0)],[leg(1,0),leg(-1,t)],{'abs'});s.box(V(-2,.35,0),X,Y,(48,.35,15),lin('3d6fa3'),.3,.1);az,el=22,17
    return s,az,el
NAMES='leg_press chest_press seated_row leg_curl leg_extension triceps_pushdown plank lat_pulldown shoulder_press hip_abduction hip_adduction biceps_curl ab_crunch pec_deck back_extension calf_raise goblet_squat hip_thrust dead_bug'.split()
def render(name,ts,W,Hh):
    sc=[mv(name,t) for t in ts];az,el=radians(sc[0][1]),radians(sc[0][2]);back=V(sin(az)*cos(el),sin(el),cos(az)*cos(el));rt=nz(np.cross(-back,Y));up=np.cross(rt,-back)
    pts=[]
    for s,_,_ in sc:
        for p in s.p:
            a=V(*p[2:5])
            if p[0]==0:pts+=[(a,max(p[11:13])),(V(*p[5:8]),max(p[11:13]))]
            else:
                b=V(*p[5:8]);c=V(*p[8:11]);w=np.cross(b,c)
                if p[0]==2 and p[11]>40:pts+=[(a+b*i*42,1) for i in(1,-1)]
                else:pts+=[(a+b*i*p[11]+c*j*p[12]+w*k*p[13],0) for i in(1,-1) for j in(1,-1) for k in(1,-1)]
    xs=[(np.dot(a,rt)-r,np.dot(a,rt)+r) for a,r in pts];ys=[(np.dot(a,up)-r,np.dot(a,up)+r) for a,r in pts];x0,x1=min(a for a,_ in xs),max(b for _,b in xs);y0,y1=min(a for a,_ in ys),max(b for _,b in ys)
    size=max((x1-x0),(y1-y0)*W/Hh)*1.12;D=260;at=rt*(x0+x1)/2+up*(y0+y1)/2;eye=at+back*D;half=size/2/(D-12)
    Ld=rt*-.55+Y*1.0+back*.65
    fn=f'/tmp/r_{name}_{os.getpid()}'
    with open(fn+'.bin','wb') as f:
        f.write(struct.pack('i',len(sc)))
        for s,_,_ in sc:f.write(np.array([*eye,*at,half,*Ld],'f4').tobytes());f.write(struct.pack('i',len(s.p)));f.write(np.array(s.p,'f4').tobytes())
    subprocess.check_call(['./r',fn+'.bin',fn+'.rgb',str(W),str(Hh)]);a=np.fromfile(fn+'.rgb','u1').reshape(len(ts),Hh,W,3);os.remove(fn+'.bin');os.remove(fn+'.rgb');return a
