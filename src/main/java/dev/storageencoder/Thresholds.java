package dev.storageencoder;

import java.util.*;
import net.minecraft.util.Mth;

/** Vanilla 26.3 measures the sum of fractional stacks before lerpDiscrete. */
final class Thresholds {
    private static final List<Integer> SINGLE=edges(27), DOUBLE=edges(54);
    static int signal(int size,int units) {
        return Mth.lerpDiscrete((units/64.0f)/size,0,15);
    }
    static boolean edge(int size,int units) {
        return units>0 && units<=size*64 && signal(size,units)>signal(size,units-1);
    }
    private static List<Integer> edges(int size) {
        List<Integer> out=new ArrayList<>();
        for (int n=1;n<=size*64;n++) if (edge(size,n)) out.add(n);
        return List.copyOf(out);
    }
    static List<Integer> values(int size) { return size==54?DOUBLE:SINGLE; }
    static int choose(int size,int base,boolean raise,int kinds,int cost) {
        return forContent(size,base,raise,kinds,kinds*cost);
    }
    static int forContent(int size,int base,boolean raise,int kinds,int units) {
        if (kinds<0 || kinds>size) return -1;
        for (int target:values(size)) {
            if (target<base || (!raise && target!=base)) continue;
            int left=target-units;
            if (left>=0 && kinds+(left+63)/64<=size) return target;
        }
        return -1;
    }
    static int capacity(int size,int base,boolean raise,int cost) {
        for (int n=size;n>=0;n--) if (choose(size,base,raise,n,cost)>0) return n;
        return -1;
    }
}
