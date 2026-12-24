package com.diy.keymapper;

import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.*;
import java.util.List;

/** Desktop tests. The user's screenshot is not distributed with the app. */
public final class LayoutCheck {
    static Path model;
    static int[] input;
    static final int W=2412,H=1080;
    static void check(boolean pass,String msg) {
        if (!pass) throw new AssertionError(msg);
    }
    static List<LayoutScan.Hit> scan(String label,int[] argb,int w,int h) throws Exception {
        long time=System.nanoTime();
        try(InputStream stream=Files.newInputStream(model)) {
            List<LayoutScan.Hit> hits=LayoutScan.detect(new LayoutScan.Frame(argb,w,h),stream);
            System.out.printf("%s: %d matched, %.2fs%n",label,hits.stream().filter(a->a.enabled).count(),(System.nanoTime()-time)/1e9);
            return hits;
        }
    }
    static void report(List<LayoutScan.Hit> hits,boolean verbose) {
        for (LayoutScan.Hit a:hits) {
            if(a.target.patchW==0) continue;
            double err=Math.hypot(a.x*W-a.target.x,a.y*H-a.target.y);
            if(verbose || !a.enabled || err>10)
                System.out.printf("%s %s %s (%d,%d) score %.3f err %.1f size %.0f%n",
                        a.enabled?"ok":"--",a.label(),a.target.title,Math.round(a.x*W),Math.round(a.y*H),a.score,err,a.r*H*2);
        }
    }
    static void validate(List<LayoutScan.Hit> hits, int w,int h,int required) {
        Profile p=LayoutScan.profile(hits,w,h,"Test");
        check(p.nodes.size()>=required,"too few nodes");
        check(p.nodes.stream().filter(a->a.code==9).count()==4,"four F positions");
        check(p.joyOn && p.sprintOn && !p.sprintToggle && p.lookOn,"joystick/sprint/look");
        check(p.sprintY()*h<578*h/1080f && p.sprintY()*h>474*h/1080f,"sprint between threshold and lock");
        check(p.nodes.stream().noneMatch(n->n.code==0xe1 || n.code==0xe5),"no Shift node");
        check(p.nodes.size()<=Profile.MAX_NODES,"board capacity");
        Profile roundTrip=Profile.fromBytes(p.toBytes());
        check(roundTrip!=null && roundTrip.nodes.size()==p.nodes.size(),"serialization");
        for(int i=0;i<p.nodes.size();i++){
            Profile.Node n=p.nodes.get(i), m=roundTrip.nodes.get(i);
            check(n.code==m.code && Math.abs(n.x-m.x)<.0001f && Math.abs(n.y-m.y)<.0001f,"node round trip");
        }
    }
    static void checkCapture() {
        // Nonzero offset, padding except on the last row, alpha ignored.
        ByteBuffer bytes=ByteBuffer.allocateDirect(23);
        bytes.position(3);
        bytes.putInt(0xff0000ff).putInt(0x00ff0080).putInt(0x44444444);
        bytes.putInt(0x0000ff00).putInt(0xffffffff);
        bytes.position(3);
        bytes.order(ByteOrder.LITTLE_ENDIAN);
        int[] rgb=LayoutScan.Frame.copyRgba(bytes,2,2,12,4);
        check(java.util.Arrays.equals(rgb,new int[]{0xff0000,0xff00,0xff,0xffffff}),"RGBA channels/stride");
        check(bytes.position()==3,"buffer offset");
        bytes.limit(22);
        try {
            LayoutScan.Frame.copyRgba(bytes,2,2,12,4);
            throw new AssertionError("short frame accepted");
        } catch (IllegalArgumentException expected) {}
    }
    public static void main(String[] args) throws Exception {
        checkCapture();
        model=Paths.get("android-app/res/raw/layout_features.bin");
        BufferedImage ref=ImageIO.read(new File(args[0]));
        check(ref.getWidth()==W && ref.getHeight()==H,"source size");
        input=ref.getRGB(0,0,W,H,null,0,W);
        if(args.length>1 && args[1].equals("--train")){
            Files.createDirectories(model.getParent());
            LayoutScan.Frame f=new LayoutScan.Frame(input.clone(),W,H);
            try(DataOutputStream out=new DataOutputStream(Files.newOutputStream(model))) {
                out.writeInt(LayoutScan.MAGIC);
                for(LayoutScan.Target t:LayoutScan.PRESET)
                    if(t.patchW>0) {
                        out.writeUTF(t.title); out.writeShort(t.key);
                        out.writeShort(t.patchW); out.writeShort(t.patchH); out.writeShort(t.diameter);
                        for(int gray:f.sample(t)) out.writeByte(gray);
                    }
            }
        }
        List<LayoutScan.Hit> base=scan("reference",input.clone(),W,H);
        report(base,true);
        for(LayoutScan.Hit a:base) if(a.enabled)
            check(Math.abs(a.r*H*2/a.target.diameter-.82f)<.035,"inset "+a.target.title);
        int w=W*2/3,h=H*2/3;
        int[] small=new int[w*h];
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) small[y*w+x]=input[(y*H/h)*W+x*W/w];
        List<LayoutScan.Hit> scaled=scan("720p",small,w,h);
        report(scaled,false);
        int[] moved=input.clone();
        for(int y=-115;y<=115;y++) for(int x=-115;x<=115;x++){
            moved[(792+y)*W+1992+x]=0xff202020;
            moved[(338+y)*W+1390+x]=input[(792+y)*W+1992+x];
        }
        List<LayoutScan.Hit> changed=scan("moved fire",moved,W,H);
        LayoutScan.Hit fire=changed.get(4);
        System.out.println("fire "+fire.x*W+" "+fire.y*H);
        check(fire.enabled&&Math.abs(fire.x*W-1390)<6&&Math.abs(fire.y*H-338)<6,"moved fire");
        int[] resized=input.clone();
        for(int y=-120;y<=120;y++) for(int x=-120;x<=120;x++){
            resized[(138+y)*W+183+x]=0xff222527;
            resized[(135+y)*W+424+x]=0xff222527;
            if(Math.abs(x)<86 && Math.abs(y)<86)
                resized[(334+y)*W+1170+x]=input[(138+Math.round(y/.74f))*W+183+Math.round(x/.74f)];
        }
        List<LayoutScan.Hit> variant=scan("smaller crouch, absent aim",resized,W,H);
        LayoutScan.Hit crouch=variant.get(2);
        System.out.printf("crouch: %.0f,%.0f diameter %.1f%n",crouch.x*W,crouch.y*H,crouch.r*H*2);
        check(crouch.enabled && Math.abs(crouch.x*W-1170)<5 && Math.abs(crouch.y*H-334)<5
                && Math.abs(crouch.r/base.get(2).r-.74)<.08,"individual scale");
        check(Math.abs(variant.get(4).r-base.get(4).r)<.001f,"other ring unchanged");
        check(!variant.get(3).enabled,"missing aim");
        check(scan("blank",new int[w*h],w,h).stream().noneMatch(a->a.enabled),"blank");
        if(args.length>2) {
            BufferedImage other=ImageIO.read(new File(args[2]));
            int ow=other.getWidth(),oh=other.getHeight();
            List<LayoutScan.Hit> negative=scan("non-layout",other.getRGB(0,0,ow,oh,null,0,ow),ow,oh);
            check(negative.stream().filter(a->a.enabled).count()<4,"non-layout must not be imported");
        }
        validate(base,W,H,34);
        Profile mapped=LayoutScan.profile(base,W,H,"Test");
        check(mapped.uses(0x15).size()==1,"reload must not also prime grenade");
        for (int[] pos:new int[][]{{0x1b,690,487},{0x0a,1590,994},{0x15,1736,905},
                {0x17,2152,503},{0x0f,2232,611},{0x18,2025,208},{0x11,2176,421}})
            check(mapped.nodes.stream().anyMatch(n->n.code==pos[0] &&
                    Math.hypot(n.x*W-pos[1],n.y*H-pos[2])<8),"key "+pos[0]);
        int[] unlocked=input.clone();
        for(int y=360;y<490;y++) java.util.Arrays.fill(unlocked,y*W+430,y*W+565,0xff242628);
        List<LayoutScan.Hit> noLock=scan("missing lock",unlocked,W,H);
        check(noLock.get(0).enabled && !noLock.get(1).enabled,"no guessing sprint without lock");
        validate(scaled,w,h,19);
        for(LayoutScan.Hit a:base) if(a.target.patchW>0 && a.target.key!=LayoutScan.RUN)
            check(a.enabled && Math.hypot(a.x*W-a.target.x,a.y*H-a.target.y)<10,"reference "+a.target.title);
        System.out.println("OK");
    }
}
