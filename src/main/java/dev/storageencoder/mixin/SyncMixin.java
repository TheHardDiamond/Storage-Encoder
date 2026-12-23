package dev.storageencoder.mixin;

import dev.storageencoder.StorageEncoder;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
abstract class SyncMixin {
    @Inject(method="handleContainerContent", at=@At("TAIL"))
    private void storage_encoder$sync(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        StorageEncoder.onContents(packet.containerId());
    }
}
