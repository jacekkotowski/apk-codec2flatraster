package pl.flatraster;
import java.io.*;
/** Background following on a clip: the key frame moved by the estimated camera movement against later frames, mean |difference| of Y at 160 x 120. */
public class Follow { public static void main(String[] a) throws Exception {
  String f=a[0]; int W=Integer.parseInt(a[1]), H=Integer.parseInt(a[2]), step=Integer.parseInt(a[3]), keyEvery=Integer.parseInt(a[4]);
  RandomAccessFile r=new RandomAccessFile(f,"r"); int fs=W*H*3/2; int n=(int)(r.length()/fs);
  int pw=160, ph=120, gw=80, gh=60; byte[] buf=new byte[W*H];
  byte[] kg=null; int[] kp=null; double[] sum=new double[3]; int cnt=0; double tOld=0,tNew=0; int turns=0;
  for (int i=0;i<n;i+=step){ r.seek((long)i*fs); r.readFully(buf);
    byte[] g=mean(buf,W,H,gw,gh); byte[] pg=mean(buf,W,H,pw,ph); int[] p=new int[pw*ph]; for(int k=0;k<p.length;k++){int v=pg[k]&255; p[k]=0xff000000|v<<16|v<<8|v;}
    if (i%keyEvery==0){kg=g;kp=p;continue;}
    long t0=System.nanoTime(); float[] o=OldShift.estimate(kg,g,gw,gh,null,10); long t1=System.nanoTime(); float[] m=ShiftEstimator.estimate(kg,g,gw,gh,null,10); long t2=System.nanoTime();
    tOld+=(t1-t0)/1e6; tNew+=(t2-t1)/1e6; if (m[2]!=0||m[3]!=1) turns++;
    float s=pw/(float)gw;
    float[][] ms={{0,0,0,1},{o[0]*s,o[1]*s,0,1},{m[0]*s,m[1]*s,m[2],m[3]}};
    for(int k=0;k<3;k++){ int[] mv=PuppetDraw.move(kp,pw,ph,ms[k]); double d=0; int c=0; for(int y=8;y<ph-8;y++)for(int x=8;x<pw-8;x++){d+=Math.abs((mv[y*pw+x]&255)-(p[y*pw+x]&255));c++;} sum[k]+=d/c; }
    cnt++;
  }
  System.out.printf("%-28s none %5.1f  shift %5.1f  new %5.1f   (%d pictures, %d with turn/zoom; %.1f / %.1f ms)%n", new File(f).getName(), sum[0]/cnt, sum[1]/cnt, sum[2]/cnt, cnt, turns, tOld/cnt, tNew/cnt);
}
 static byte[] mean(byte[] y,int W,int H,int gw,int gh){ byte[] g=new byte[gw*gh]; for(int j=0;j<gh;j++)for(int i=0;i<gw;i++){int x0=i*W/gw,x1=(i+1)*W/gw,y0=j*H/gh,y1=(j+1)*H/gh,s=0,c=0; for(int yy=y0;yy<y1;yy++)for(int xx=x0;xx<x1;xx++){s+=y[yy*W+xx]&255;c++;} g[j*gw+i]=(byte)(s/c);} return g; }
}
