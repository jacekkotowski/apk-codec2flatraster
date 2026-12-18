package pl.flatraster;
import java.io.*;
/** Bytes of the camera object alone in the point coder: 0.35 (one point, shift) against 0.36 (two points, shift, turn, zoom), on a clip. */
public class CamBytes { public static void main(String[] a) throws Exception {
  String f=a[0]; int W=Integer.parseInt(a[1]), H=Integer.parseInt(a[2]), step=Integer.parseInt(a[3]), keyEvery=Integer.parseInt(a[4]);
  RandomAccessFile r=new RandomAccessFile(f,"r"); int fs=W*H*3/2, n=(int)(r.length()/fs); byte[] buf=new byte[W*H];
  Points p1=new Points(new int[]{30,8,1}), p2=new Points(new int[]{30,8,2}); byte[] kg=null; int b1=0,b2=0,c=0;
  for (int i=0;i<n;i+=step){ r.seek((long)i*fs); r.readFully(buf); byte[] g=Follow.mean(buf,W,H,80,60);
    if (i%keyEvery==0){kg=g;p1.reset();p2.reset();}
    float[] o=OldShift.estimate(kg,g,80,60,null,10), m=ShiftEstimator.estimate(kg,g,80,60,null,10);
    int[] u1={512+Math.round(o[0]*4),512+Math.round(o[1]*4)}; int[] u2=new int[4]; PuppetDraw.camToUnits(m,80,u2,0);
    b1+=p1.encode(new int[]{0,0,1},u1).length; b2+=p2.encode(new int[]{0,0,1},u2).length; c++; }
  System.out.printf("%-20s camera bytes a picture: 0.35 %.2f, 0.36 %.2f%n", new File(f).getName(), b1/(double)c, b2/(double)c);
}}
