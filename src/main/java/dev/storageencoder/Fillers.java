package dev.storageencoder;

import java.util.function.Function;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.*;
import static dev.storageencoder.Model.*;

/** Exact stack templates. The full-stack material contributes 64 units per full slot. */
record Fillers(ItemStack bulk,ItemStack unit) {
    Fillers {
        if (bulk==null || bulk.isEmpty() || bulk.getMaxStackSize()>64 || 64%bulk.getMaxStackSize()!=0)
            throw new IllegalArgumentException("整组物品的堆叠上限必须能整除 64");
        if (unit==null || unit.isEmpty() || unit.getMaxStackSize()!=64)
            throw new IllegalArgumentException("零头物品必须能堆叠 64 个");
        bulk=bulk.copyWithCount(1);
        unit=unit.copyWithCount(1);
    }
    static Fillers defaults() { return new Fillers(new ItemStack(Items.SHEARS),new ItemStack(Items.BARRIER)); }
    static Fillers load(Model data,Function<Sample,ItemStack> decode) {
        return new Fillers(data.bulkFiller==null?new ItemStack(Items.SHEARS):decode.apply(data.bulkFiller),
                data.unitFiller==null?new ItemStack(Items.BARRIER):decode.apply(data.unitFiller));
    }
    static ItemStack byId(String input) {
        var key=Identifier.tryParse(input.trim());
        if (key==null || !BuiltInRegistries.ITEM.containsKey(key)) throw new IllegalArgumentException("未知物品 ID · "+input);
        ItemStack stack=new ItemStack(BuiltInRegistries.ITEM.getValue(key));
        if (stack.isEmpty()) throw new IllegalArgumentException("不能选择空气");
        return stack;
    }
    static String id(ItemStack stack) { return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(); }
    boolean isMarker(ItemStack stack) { return Slots.matches(stack,bulk) || Slots.matches(stack,unit); }
    boolean shared() { return Slots.matches(bulk,unit); }
    int bulkValue() { return 64/bulk.getMaxStackSize(); }
    ItemStack fullStack() { return bulk.copyWithCount(bulk.getMaxStackSize()); }
    String summary(int units) {
        int groups=units/64,rest=units%64;
        if (units==0) return "无需填充物";
        String big=bulk.getHoverName().getString()+" ×"+(groups*bulk.getMaxStackSize());
        String small=unit.getHoverName().getString()+" ×"+rest;
        if (shared()) return unit.getHoverName().getString()+" ×"+units;
        return groups==0?small:rest==0?big:big+" + "+small;
    }
}
