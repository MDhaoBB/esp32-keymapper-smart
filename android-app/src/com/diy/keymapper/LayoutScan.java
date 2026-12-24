package com.diy.keymapper;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

/** Offline, single-frame preset. Has no Android or board dependencies. */
final class LayoutScan {
    static final int GRID = 20, MAGIC = 0x4c415932;
    static final int JOY = -1, RUN = -2, LOCK = -3;
    static final float INSET = .82f;
    static final class Target {
        final String title;
        final int key, x, y, patchW, patchH, diameter;
        Target(String title, int key, int x, int y, int w, int h, int d) {
            this.title = title; this.key = key; this.x = x; this.y = y;
            patchW = w; patchH = h; diameter = d;
        }
    }

    // Source annotations are used ONLY to build descriptors and for tests.
    // The runtime searches the whole frame, not a region around these centers.
    static final Target[] PRESET = {
        new Target("移動輪盤", JOY, 498,791,298,298,286),
        new Target("按住 Shift 奔跑", RUN, 498,578,38,49,72),
        new Target("蹲下", 0x06, 183,138,122,109,226),
        new Target("瞄準", Keys.MOUSE_RIGHT, 424,135,164,164,224),
        new Target("開火", Keys.MOUSE_LEFT, 1992,792,150,150,228),
        new Target("跳躍", 0x2c, 2197,746,76,98,142),
        new Target("趴下", 0x1d, 2165,920,110,63,148),
        new Target("左探頭", 0x14, 1746,392,68,86,124),
        new Target("右探頭", 0x08, 1923,392,68,86,124),
        new Target("靜步", 0x39, 2075,407,66,56,86),
        new Target("換彈", 0x15, 1736,905,88,88,88),
        new Target("地圖", 0x10, 99,810,72,58,90),
        new Target("背包", 0x2b, 226,968,77,81,128),
        new Target("標記", Keys.MOUSE_MIDDLE, 812,506,43,46,64),
        new Target("拔銷溫雷", 0x1b, 690,487,73,72,110),
        new Target("雷射", 0x17, 2152,503,49,46,66),
        new Target("場景交互", 0x09, 1340,556,64,55,76),
        new Target("搜索容器", 0x09, 1340,652,61,59,76),
        new Target("駕駛", 0x09, 1594,562,66,61,76),
        new Target("乘坐", 0x09, 1594,658,62,61,76),
        new Target("主武器", 0x1e, 1125,996,87,38,96),
        new Target("第二武器", 0x1f, 1381,996,174,38,96),
        new Target("手槍", 0x20, 933,996,62,38,95),
        new Target("開火模式", 0x05, 1124,908,132,36,50),
        new Target("副位開火模式", 0x05, 1380,908,132,36,50),
        new Target("切換倍率", Keys.MOUSE_BACK, 706,311,57,53,88),
        new Target("檢查彈匣", Keys.MOUSE_FORWARD, 1864,1003,77,83,106),
        new Target("使用當前投擲物", 0x0a,1590,994,92,44,96),
        new Target("快速壓彈", 0x19,946,504,72,78,100),
        new Target("展開兩腳架", 0x0e,1824,879,62,60,77),
        new Target("戰術手電", 0x0f,2232,611,56,52,69),
        new Target("頭盔目鏡 / 熱成像", 0x11,2176,421,56,52,68),
        new Target("檢視武器", 0x18,2025,208,55,50,68),
        new Target("處決", 0x1c,1939,622,76,94,98),
        new Target("地面物品列表", 0x12,1627,347,53,49,68),
        new Target("隊伍指令", 0x0b,1831,313,54,58,80),
        new Target("近戰武器", 0x21,0,0,0,0,94),
        // Calibration only. Never offer the auto-run lock as an editable button.
        new Target("自動衝刺鎖定區", LOCK,498,425,60,61,98)
    };

    static final class Hit {
        final Target target;
        float x, y, r, score;
        boolean enabled;
        Hit(Target t) { target = t; r = INSET * t.diameter / 2160; }
        String label() {
            return target.key == JOY ? "WASD" : target.key == RUN ? "左Shift" : Keys.name(target.key);
        }
    }

    static Profile profile(List<Hit> hits, int w, int h, String name) {
        Profile p = new Profile();
        p.name = name; p.screenW = w; p.screenH = h; p.joyOn = false;
        p.lookX = .42f; p.lookY = .30f; p.lookW = .265f; p.lookH = .46f;
        Hit run = null;
        for (Hit hit : hits) {
            if (!hit.enabled) continue;
            if (hit.target.key == LOCK) continue;
            if (hit.target.key == JOY) {
                p.joyOn = true; p.joyX = hit.x; p.joyY = hit.y; p.joyR = hit.r;
            } else if (hit.target.key == RUN) {
                run = hit;
            } else {
                Profile.Node n = new Profile.Node(Profile.HOLD, hit.target.key, hit.x, hit.y);
                n.size = hit.r;
                p.nodes.add(n);
            }
        }
        if (run != null && p.joyOn) {
            float reach = (p.joyY - run.y) / p.joyR;
            if (reach >= 1.1f && reach <= 8) {
                p.sprintOn = true; p.sprintToggle = false; p.sprintReach = reach; p.sprintSize = run.r;
            }
        }
        return p;
    }

    static final class Frame {
        final int w, h;
        final int[] lum;
        // ImageReader can pad each row, but the final row need not include padding.
        static int[] copyRgba(ByteBuffer bytes, int w, int h, int rowStride, int pixelStride) {
            if (w <= 0 || h <= 0 || pixelStride != 4 || rowStride % 4 != 0 || rowStride < w * 4
                    || (h - 1L) * rowStride + w * 4L > bytes.remaining())
                throw new IllegalArgumentException("Invalid RGBA frame");
            IntBuffer rgba = bytes.duplicate().order(ByteOrder.BIG_ENDIAN).asIntBuffer();
            int[] pixels = new int[w*h];
            for (int y = 0; y < h; y++) {
                rgba.position(y * (rowStride / 4));
                rgba.get(pixels, y*w, w);
            }
            for (int i = 0; i < pixels.length; i++) pixels[i] >>>= 8;
            return pixels;
        }
        Frame(int[] pixels, int w, int h) {
            this.w = w; this.h = h; lum = pixels;
            for (int i = 0; i < pixels.length; i++) {
                int c = pixels[i];
                lum[i] = ((c >> 16 & 255) * 3 + (c >> 8 & 255) * 5 + (c & 255) * 2) / 10;
            }
        }
        private Frame(Frame src) {
            w = src.w / 2; h = src.h / 2;
            lum = new int[w*h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int i = 2*y*src.w + 2*x;
                lum[y*w+x] = (src.lum[i] + src.lum[i+1] + src.lum[i+src.w] + src.lum[i+src.w+1])/4;
            }
        }
        int[] sample(Target t) {
            int[] patch = new int[GRID*GRID];
            int[] offsets = offsets(w, t.patchW, t.patchH);
            for (int i = 0; i < patch.length; i++) patch[i] = lum[t.y*w+t.x+offsets[i]];
            return patch;
        }
    }

    private static int[] offsets(int stride, float width, float height) {
        int[] out = new int[GRID*GRID];
        for (int i = 0; i < out.length; i++) {
            float x = ((i%GRID + .5f)/GRID - .5f) * width;
            float y = ((i/GRID + .5f)/GRID - .5f) * height;
            out[i] = Math.round(y)*stride + Math.round(x);
        }
        return out;
    }

    private static final class Pattern {
        final int[] values, probes = new int[12];
        final float norm;
        final int[] sparse = new int[49];
        final float sparseNorm;
        Pattern(int[] v) {
            values = v;
            int sum = 0;
            for (int i : v) sum += i;
            float energy = 0;
            for (int i = 0; i < v.length; i++) {
                v[i] = v[i]*GRID*GRID - sum;
                energy += (float)v[i]*v[i];
            }
            norm = (float)Math.sqrt(energy);
            int total = 0;
            float power = 0;
            for(int i=0;i<sparse.length;i++) {
                total += sparse[i] = v[(i/7)*3*GRID + (i%7)*3];
            }
            for(int i=0;i<sparse.length;i++) {
                sparse[i] -= total/sparse.length;
                power += (float)sparse[i]*sparse[i];
            }
            sparseNorm = (float)Math.sqrt(power);
            // Contrast probes in separate parts of the icon discard flat patches cheaply.
            for (int j = 0; j < probes.length; j++) {
                int sign = j%2 == 0 ? 1 : -1, best = Integer.MIN_VALUE;
                for (int i = 0; i < v.length; i++) {
                    boolean near = false;
                    for (int k = j%2; k < j; k += 2) {
                        int a = probes[k];
                        if (Math.abs(i%GRID-a%GRID) + Math.abs(i/GRID-a/GRID) < 5) near = true;
                    }
                    if (!near && v[i]*sign > best) { best = v[i]*sign; probes[j] = i; }
                }
            }
        }
        float score(int[] lum, int base, int[] off, boolean coarse) {
            int[] weights=coarse ? sparse : values;
            int sum = 0, sq = 0;
            long dot = 0;
            for (int i = 0; i < off.length; i++) {
                int n = lum[base + off[i]];
                sum += n; sq += n*n; dot += (long)n*weights[i];
            }
            double energy = sq - (double)sum*sum / off.length;
            if (energy < 6*off.length || dot <= 0) return 0;
            return (float)(dot / ((coarse?sparseNorm:norm) * Math.sqrt(energy)));
        }
    }

    private static final class Peak {
        final float score, scale;
        final int x,y;
        Peak(int x, int y, float scale, float score) {
            this.x=x; this.y=y; this.scale=scale; this.score=score;
        }
    }

    private static void add(List<Peak> best, Peak p, int gap) {
        for (int i = 0; i < best.size(); i++) {
            Peak old = best.get(i);
            if (Math.abs(p.x-old.x) < gap && Math.abs(p.y-old.y) < gap) {
                if (old.score >= p.score) return;
                best.remove(i); break;
            }
        }
        int at = 0;
        while (at < best.size() && best.get(at).score >= p.score) at++;
        best.add(at,p);
        if (best.size() > 6) best.remove(6);
    }

    private static List<Peak> find(Frame image, Frame small, int factor, Target t, Pattern pattern)
            throws InterruptedException {
        List<Peak> rough = new ArrayList<>(), peaks = new ArrayList<>();
        float nominal = image.h / 1080f;
        int gap = Math.max(6, Math.round(nominal * t.diameter * .4f));
        for (int level = -5; level <= 5; level++) {
            if (Thread.interrupted()) throw new InterruptedException();
            float scale = nominal * (float)Math.pow(1.11, level);
            float w = scale*t.patchW/factor, h = scale*t.patchH/factor;
            int mx = (int)Math.ceil(w/2), my = (int)Math.ceil(h/2);
            int step = Math.max(1, Math.round(Math.min(w,h)/15));
            int[] off = offsets(small.w,w,h), checks = new int[12], pixels = small.lum;
            for (int i=0; i<checks.length; i++) checks[i] = off[pattern.probes[i]];
            int[] sparse=new int[49];
            for (int i=0; i<sparse.length; i++) sparse[i]=off[(i/7)*3*GRID+(i%7)*3];
            for (int y=my; y<small.h-my; y+=step) {
                for (int x=mx; x<small.w-mx; x+=step) {
                    int center = y*small.w+x;
                    int contrast = pixels[center+checks[0]]-pixels[center+checks[1]]
                            +pixels[center+checks[2]]-pixels[center+checks[3]];
                    if (contrast < 7) continue;
                    for (int i=4; i<12; i+=2) contrast += pixels[center+checks[i]]-pixels[center+checks[i+1]];
                    if (contrast < 35) continue;
                    if (pattern.score(pixels,center,sparse,true)<.22f) continue;
                    float score = pattern.score(pixels,center,off,false);
                    if (score > .39f && (rough.size()<6 || score>rough.get(5).score))
                        add(rough,new Peak(x*factor,y*factor,scale,score),gap);
                }
            }
        }
        for (Peak p : rough) {
            int range = Math.max(factor, Math.round(Math.min(t.patchW,t.patchH)*p.scale/22));
            for (int i=-2; i<=2; i++) {
                float s = p.scale*(1f+i*.026f);
                int[] of = offsets(image.w,t.patchW*s,t.patchH*s);
                int mx = (int)Math.ceil(t.patchW*s/2), my = (int)Math.ceil(t.patchH*s/2);
                for (int y=Math.max(my,p.y-range); y<=Math.min(image.h-my-1,p.y+range); y++)
                    for (int x=Math.max(mx,p.x-range); x<=Math.min(image.w-mx-1,p.x+range); x++) {
                        float score = pattern.score(image.lum,y*image.w+x,of,false);
                        if (score >= .68f) add(peaks,new Peak(x,y,s,score),gap);
                    }
            }
        }
        // A coarse pass may lock onto an adjacent scale, especially on the two fire icons.
        // Recheck the local center at full resolution without repeating the global search.
        for (int index = 0; index < peaks.size(); index++) {
            Peak p = peaks.get(index);
            if (p.score >= .999f) continue;
            Peak best = p;
            int level = Math.round((float)(Math.log(p.scale / nominal) / Math.log(1.11)));
            for (int j = -6; j <= 6; j++) {
                float s = nominal * (float)Math.pow(1.11, level + j * .25);
                int mx = (int)Math.ceil(t.patchW*s/2), my = (int)Math.ceil(t.patchH*s/2);
                int[] off = offsets(image.w,t.patchW*s,t.patchH*s);
                for (int y=Math.max(my,p.y-2); y<=Math.min(image.h-my-1,p.y+2); y++)
                    for (int x=Math.max(mx,p.x-2); x<=Math.min(image.w-mx-1,p.x+2); x++) {
                        float score = pattern.score(image.lum,y*image.w+x,off,false);
                        if (score > best.score) best = new Peak(x,y,s,score);
                    }
            }
            peaks.set(index,best);
        }
        peaks.sort((a,b) -> Float.compare(b.score,a.score));
        return peaks;
    }

    static List<Hit> detect(Frame image, InputStream model) throws IOException, InterruptedException {
        Frame small = image;
        int factor = 1;
        while (small.h >= 900) { small = new Frame(small); factor *= 2; }
        DataInputStream in = new DataInputStream(model);
        if (in.readInt() != MAGIC) throw new IOException("識別樣本版本不符");
        List<Hit> hits = new ArrayList<>();
        for (Target t : PRESET) {
            Hit hit = new Hit(t);
            hits.add(hit);
            if (t.patchW == 0) continue;
            if (!in.readUTF().equals(t.title) || in.readShort()!=t.key || in.readUnsignedShort()!=t.patchW
                    || in.readUnsignedShort()!=t.patchH || in.readUnsignedShort()!=t.diameter)
                throw new IOException("識別樣本與鍵位不符");
            int[] patch = new int[GRID*GRID];
            for (int i=0; i<patch.length; i++) patch[i] = in.readUnsignedByte();
            List<Peak> peaks = find(image,small,factor,t,new Pattern(patch));
            if (peaks.isEmpty()) continue;
            Peak best = peaks.get(0);
            // Left and right fire buttons share a glyph. Use the rightmost strong hit.
            if (t.key == Keys.MOUSE_LEFT || t.key == 0x05) {
                float limit = Math.max(.72f,best.score-.15f);
                boolean right = t.key == Keys.MOUSE_LEFT || t.x > 1206;
                for (Peak p : peaks)
                    if (p.score >= limit && (right ? p.x>best.x : p.x<best.x)) best = p;
            }
            hit.x = best.x/(float)image.w; hit.y = best.y/(float)image.h;
            hit.r = INSET * t.diameter * best.scale / (2*image.h);
            hit.score = best.score;
            hit.enabled = best.score >= .78f;
            for (Hit other : hits) {
                if (other == hit || !other.enabled) continue;
                if (Math.hypot((other.x-hit.x)*image.w,(other.y-hit.y)*image.h)
                        < Math.min(other.r,hit.r)*image.h) {
                    if (other.score >= hit.score || !hit.enabled) hit.enabled = false;
                    else other.enabled = false;
                }
            }
        }
        Hit lock = hits.remove(hits.size()-1);
        calibrate(hits.get(0),hits.get(1),lock,image.w,image.h);
        return hits;
    }

    // Aim between the walk/run threshold (03) and the bottom edge of the lock (02).
    // Leave headroom for the mapper's varying stick travel and wire quantization.
    static void calibrate(Hit joy, Hit run, Hit lock, int w, int h) {
        float threshold = joy.y-run.y, limit = joy.y-lock.y-lock.r/INSET;
        float reach = Math.round((threshold+limit)*50/joy.r)/100f;
        if (!joy.enabled || !run.enabled || !lock.enabled
                || Math.abs(joy.x-run.x)*w > run.r*h || Math.abs(joy.x-lock.x)*w > lock.r*h
                || threshold <= joy.r || reach<1.1f || reach>8
                || reach*joy.r*.90f <= threshold || reach*joy.r*1.10f >= limit) {
            run.enabled = false;
            return;
        }
        run.x=joy.x;
        run.y=joy.y-reach*joy.r;
    }
}
