package com.scriptcraft.network;

import com.scriptcraft.registry.ScriptBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Shift + wheel. One relative quarter-turn, never an absolute client-provided angle. */
public record DynamicTextureTurnPacket(BlockPos pos, Direction face, boolean clockwise) {
    public static void encode(DynamicTextureTurnPacket packet, FriendlyByteBuf buf) {
        buf.writeBlockPos(packet.pos);
        buf.writeEnum(packet.face);
        buf.writeBoolean(packet.clockwise);
    }

    public static DynamicTextureTurnPacket decode(FriendlyByteBuf buf) {
        return new DynamicTextureTurnPacket(buf.readBlockPos(), buf.readEnum(Direction.class), buf.readBoolean());
    }

    // Registered with consumerMainThread. Recheck the player's actual sight line
    // so neither a forged target nor a stale scroll can rotate through a wall.
    public static void handle(DynamicTextureTurnPacket packet, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player == null || !player.isAlive() || player.isSpectator() || !player.isShiftKeyDown()) return;
        if (!player.serverLevel().isLoaded(packet.pos) || !player.canReach(packet.pos, 1.0D)) return;
        if (!(player.serverLevel().getBlockState(packet.pos).getBlock() instanceof ScriptBlock block)) return;
        if (!(player.pick(player.getBlockReach(), 1.0F, false) instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK || !packet.pos.equals(hit.getBlockPos())
                || packet.face != hit.getDirection()) return;
        block.rotateTexture(player, packet.pos, packet.face, packet.clockwise ? 1 : -1);
    }
}
