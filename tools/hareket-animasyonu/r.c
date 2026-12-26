// kullanım: r in.bin out.rgb W H ; ilkeller: 20 float
#include <stdio.h>
#include <stdlib.h>
#include <math.h>
#include <string.h>
typedef struct{float x,y,z;}V;
static inline V v(float a,float b,float c){V r={a,b,c};return r;}
static inline V add(V a,V b){return v(a.x+b.x,a.y+b.y,a.z+b.z);}static inline V sub(V a,V b){return v(a.x-b.x,a.y-b.y,a.z-b.z);}
static inline V mul(V a,float s){return v(a.x*s,a.y*s,a.z*s);}static inline float dot(V a,V b){return a.x*b.x+a.y*b.y+a.z*b.z;}
static inline V cross(V a,V b){return v(a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x);}
static inline float len(V a){return sqrtf(dot(a,a));}static inline V nrm(V a){return mul(a,1/len(a));}
static inline float cl(float x,float a,float b){return x<a?a:x>b?b:x;}
typedef struct{int type,group;V a,b,c;float p[4];V col;float spec,k;V bc;float br;}P; // type,group,a3,b3,c3,p4,col3,spec,k =20
static P pr[400];static int n;
static float sd(const P*q,V p){
 if(q->type==0){V ba=sub(q->b,q->a);float l2=dot(ba,ba),rr=q->p[0]-q->p[1],a2=l2-rr*rr,il2=1/l2;V pa=sub(p,q->a);float y=dot(pa,ba),z=y-l2;V t=sub(mul(pa,l2),mul(ba,y));float x2=dot(t,t),y2=y*y*l2,z2=z*z*l2;float k=(rr>0?1:rr<0?-1:0)*rr*rr*x2;
  if((z>0?1:-1)*a2*z2>k)return sqrtf(x2+z2)*il2-q->p[1];if((y>0?1:-1)*a2*y2<k)return sqrtf(x2+y2)*il2-q->p[0];return(sqrtf(x2*a2*il2)+y*rr)*il2-q->p[0];}
 V d=sub(p,q->a);V w=cross(q->b,q->c);V l=v(dot(d,q->b),dot(d,q->c),dot(d,w));
 if(q->type==1){V a=v(l.x/q->p[0],l.y/q->p[1],l.z/q->p[2]),b=v(a.x/q->p[0],a.y/q->p[1],a.z/q->p[2]);float k0=len(a),k1=len(b);return k1<1e-6?-fminf(q->p[0],fminf(q->p[1],q->p[2])):k0*(k0-1)/k1;}
 float r=q->p[3];V e=v(fabsf(l.x)-q->p[0]+r,fabsf(l.y)-q->p[1]+r,fabsf(l.z)-q->p[2]+r);V m=v(fmaxf(e.x,0),fmaxf(e.y,0),fmaxf(e.z,0));return len(m)+fminf(fmaxf(e.x,fmaxf(e.y,e.z)),0)-r;}
#define NG 8
static float map(V p,const int*ix,int m){float g[NG];for(int i=0;i<NG;i++)g[i]=1e9;
 for(int i=0;i<m;i++){const P*q=&pr[ix[i]];float d=sd(q,p);if(q->group==0){if(d<g[0])g[0]=d;}else{float k=q->k,h=fmaxf(k-fabsf(g[q->group]-d),0)/k;g[q->group]=fminf(g[q->group],d)-h*h*k*.25f;}}
 float b=1e9;for(int i=1;i<NG;i++){float h=fmaxf(1.f-fabsf(b-g[i]),0);b=fminf(b,g[i])-h*h*.25f;}return fminf(b,g[0]);}
static int cull(V o,V d,float mg,float cone,int*ix,const int*src,int m){int c=0;for(int i=0;i<m;i++){const P*q=&pr[src[i]];V w=sub(q->bc,o);float t=fmaxf(dot(w,d),0);V e=sub(w,mul(d,t));float r=q->br+mg+t*cone;if(dot(e,e)<r*r)ix[c++]=src[i];}return c;}
int main(int c,char**a){int W=atoi(a[3]),H=atoi(a[4]);FILE*f=fopen(a[1],"rb");int nf;fread(&nf,4,1,f);FILE*o=fopen(a[2],"wb");unsigned char*im=malloc(W*H*3);
 for(int fr=0;fr<nf;fr++){float cam[10];fread(cam,4,10,f);fread(&n,4,1,f);for(int i=0;i<n;i++){float x[20];fread(x,4,20,f);P*q=&pr[i];q->type=x[0];q->group=x[1];q->a=v(x[2],x[3],x[4]);q->b=v(x[5],x[6],x[7]);q->c=v(x[8],x[9],x[10]);memcpy(q->p,x+11,16);q->col=v(x[15],x[16],x[17]);q->spec=x[18];q->k=x[19];
   if(q->type==0){q->bc=mul(add(q->a,q->b),.5);q->br=len(sub(q->a,q->b))/2+fmaxf(q->p[0],q->p[1]);}else{q->bc=q->a;q->br=q->type==1?fmaxf(q->p[0],fmaxf(q->p[1],q->p[2])):sqrtf(q->p[0]*q->p[0]+q->p[1]*q->p[1]+q->p[2]*q->p[2]);}}
  V eye=v(cam[0],cam[1],cam[2]),at=v(cam[3],cam[4],cam[5]);float half=cam[6];V fw=nrm(sub(at,eye)),rt=nrm(cross(fw,v(0,1,0))),up=cross(rt,fw);V L=nrm(v(cam[7],cam[8],cam[9]));
  int all[400];for(int i=0;i<n;i++)all[i]=i;
  for(int ty=0;ty<H;ty+=8)for(int tx=0;tx<W;tx+=8){float u=((tx+4.f)/W*2-1)*half,w=(1-(ty+4.f)/H*2)*half*H/W;V cd=nrm(add(fw,add(mul(rt,u),mul(up,w))));int ix[400];int m=cull(eye,cd,2.5,half*2/W*6,ix,all,n);
   for(int y=ty;y<ty+8&&y<H;y++)for(int x=tx;x<tx+8&&x<W;x++){float u=((x+.5f)/W*2-1)*half,w=(1-(y+.5f)/H*2)*half*H/W;V d=nrm(add(fw,add(mul(rt,u),mul(up,w))));
    float tg=d.y<0?-eye.y/d.y:1e9,t=1e9;int hit=0;
    if(m){t=1e9;for(int i=0;i<m;i++){P*q=&pr[ix[i]];float s=len(sub(q->bc,eye))-q->br-2;if(s<t)t=s;}float tm=len(sub(at,eye))+150;for(int i=0;i<160&&t<tm&&t<tg;i++){float h=map(add(eye,mul(d,t)),ix,m);if(h<.012f){hit=1;break;}t+=h*.9f;}}
    float vy=(float)y/H;V bg=v(.93f-.10f*vy,.945f-.10f*vy,.96f-.095f*vy);V col=bg;
    if(hit||tg<1e8){V p,N,base;float sp;if(hit){p=add(eye,mul(d,t));float e=.05;V g=v(0,0,0);V k[4]={v(1,-1,-1),v(-1,-1,1),v(-1,1,-1),v(1,1,1)};for(int i=0;i<4;i++)g=add(g,mul(k[i],map(add(p,mul(k[i],e)),ix,m)));N=nrm(g);
       V cs=v(0,0,0);float ws=0,ss=0;for(int i=0;i<m;i++){P*q=&pr[ix[i]];float dd=sd(q,p);if(dd<4){float wt=expf(-(dd)*(q->group?8.f:14.f));cs=add(cs,mul(q->col,wt));ss+=q->spec*wt;ws+=wt;}}base=mul(cs,1/ws);sp=ss/ws;}
      else{p=add(eye,mul(d,tg));N=v(0,1,0);base=v(.8,.82,.85);sp=0;}
      int sx[400];int sm=cull(add(p,mul(N,.2)),L,1.5,.12,sx,all,n);float sh=1;float s=.6;for(int i=0;i<60&&s<130&&sm;i++){float h=map(add(add(p,mul(N,.15)),mul(L,s)),sx,sm);sh=fminf(sh,9*h/s);if(sh<.005)break;s+=cl(h,.35,6);}sh=cl(sh,0,1);sh=sh*sh*(3-2*sh);
      int ax[400];int am=0;for(int i=0;i<n;i++){float r=pr[i].br+9;V e=sub(pr[i].bc,p);if(dot(e,e)<r*r)ax[am++]=i;}float ao=0,sc=1;if(am)for(int i=1;i<=5;i++){float h=i*i*.32f;float dd=map(add(p,mul(N,h)),ax,am);ao+=fmaxf(h-dd,0)*sc/h*.32f;sc*=.8;}ao=cl(1-ao,0.12,1);
      if(hit){float df=fmaxf(dot(N,L),0);V H2=nrm(sub(L,d));float s2=powf(fmaxf(dot(N,H2),0),12+sp*70)*sp*sh;float rim=powf(1-fmaxf(-dot(N,d),0),3);float hem=.5f+.5f*N.y;float fill=fmaxf(dot(N,nrm(v(-L.x,.3,L.z))),0);
       V lt=add(add(mul(v(1.,.95,.88),1.25f*df*sh),mul(v(.42,.46,.53),(.45f+.75f*hem)*ao)),mul(v(.30,.33,.38),fill*ao));col=v(base.x*lt.x,base.y*lt.y,base.z*lt.z);col=add(col,mul(v(1,1,1),s2*.7f+rim*.12f*ao));}
      else{float r=len(sub(v(p.x,0,p.z),v(at.x,0,at.z)));float fd=cl(1-(r-45)/90,0,1);float dk=(.42f+.58f*sh)*(.45f+.55f*ao);V gc=mul(bg,1-(1-dk)*.62f);col=add(mul(gc,fd),mul(bg,1-fd));}
     }
    if(hit){col=v(col.x/(1+.18f*col.x),col.y/(1+.18f*col.y),col.z/(1+.18f*col.z));col=v(powf(col.x,.4545f),powf(col.y,.4545f),powf(col.z,.4545f));}
    unsigned char*q=im+(y*W+x)*3;q[0]=cl(col.x,0,1)*255;q[1]=cl(col.y,0,1)*255;q[2]=cl(col.z,0,1)*255;}}
  fwrite(im,1,W*H*3,o);}
 fclose(o);return 0;}
