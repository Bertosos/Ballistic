#include <stdint.h>
#include <string.h>
#include <math.h>
#define B 512
#define H 288
static inline int mn(int a,int b){return a<b?a:b;} static inline int mx(int a,int b){return a>b?a:b;}
static inline uint8_t cl(int v){return v<0?0:v>255?255:v;}
static void st(int n,int q,double off,double m,int*a,int*b,int*g){for(int i=0;i<n;i++){double p=(i-off)/m;int k=(int)floor(p);g[i]=(int)floor((p-k)*256+0.5);if(k<-1||k>=q){a[i]=-1;continue;}a[i]=mx(k,0);b[i]=mn(k+1,q-1);}}
/* wie Auswerter.netzeingabe */
void eingabe(const uint8_t*y,const uint8_t*u,const uint8_t*v,int w,int h,uint8_t*z){
  double m=(double)B/(w>h?w:h),ox=B/2.0-m*w/2,oy=H/2.0-m*h/2; int sa[B],sb[B],sg[B],za[H],zb[H],zg[H];
  st(B,w,ox,m,sa,sb,sg); st(H,h,oy,m,za,zb,zg); int n=B*H,wc=w/2,cm=wc-1,zm=h/2-1;
  for(int r=0;r<H;r++){ if(za[r]<0){for(int k=0;k<3;k++)memset(z+k*n+r*B,0,B);continue;}
    const uint8_t*ya=y+za[r]*w,*yb=y+zb[r]*w; int ca=mn(za[r]>>1,zm)*wc,cb=mn(zb[r]>>1,zm)*wc,gy=zg[r];
    for(int x=0;x<B;x++){int i=r*B+x; if(sa[x]<0){z[i]=z[n+i]=z[2*n+i]=0;continue;}
      int gx=sg[x],g11=gx*gy,g10=(gx<<8)-g11,g01=(gy<<8)-g11,g00=65536-g11-g10-g01,l=mn(sa[x]>>1,cm),q=mn(sb[x]>>1,cm);
      #define MI(A,BB,L,R) ((g00*A[L]+g10*A[R]+g01*BB[L]+g11*BB[R]+32768)>>16)
      int yy=MI(ya,yb,sa[x],sb[x]),uu=MI((u+ca),(u+cb),l,q)-128,vv=MI((v+ca),(v+cb),l,q)-128,c=298*(yy-16)+128;
      z[i]=cl((c+409*vv)>>8); z[n+i]=cl((c-100*uu-208*vv)>>8); z[2*n+i]=cl((c+516*uu)>>8);}}
}
