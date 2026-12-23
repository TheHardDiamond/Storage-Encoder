package dev.watersort.mixin;

import dev.watersort.WaterSort;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class SyncMixin {
    @Inject(method="handleContainerContent", at=@At("TAIL"))
    private void watersort$sync(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        WaterSort.onContents(packet.containerId());
    }
}
