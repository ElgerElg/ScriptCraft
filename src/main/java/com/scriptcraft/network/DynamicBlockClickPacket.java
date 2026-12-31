package com.scriptcraft.network;

import com.scriptcraft.registry.ScriptBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Клиент -> сервер: ПКМ по динамическому блоку-хамелеону с модификатором Ctrl
 * (ванила не передаёт состояние Ctrl в ServerboundUseItemOnPacket).
 * Позволяет красить или сбрасывать конкретную грань блока/модели через Ctrl + ПКМ.
 */
public record DynamicBlockClickPacket(BlockPos pos, Direction face, boolean ctrlHeld, boolean shiftHeld) {

    public static void encode(DynamicBlockClickPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        buf.writeByte(p.face.get3DDataValue());
        buf.writeBoolean(p.ctrlHeld);
        buf.writeBoolean(p.shiftHeld);
    }

    public static DynamicBlockClickPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        Direction face = Direction.from3DDataValue(buf.readByte() & 7);
        boolean ctrl = buf.readBoolean();
        boolean shift = buf.readBoolean();
        return new DynamicBlockClickPacket(pos, face, ctrl, shift);
    }

    public static void handle(DynamicBlockClickPacket p, Supplier<NetworkEvent.Context> ctx) {
        NetworkEvent.Context context = ctx.get();
        context.enqueueWork(() -> {
            ServerPlayer player = context.getSender();
            if (player == null || player.isSpectator()) return;
            if (player.distanceToSqr(p.pos.getX() + 0.5, p.pos.getY() + 0.5, p.pos.getZ() + 0.5) > 64.0) return;
            if (!player.level().isLoaded(p.pos)) return;
            BlockState state = player.level().getBlockState(p.pos);
            if (state.getBlock() instanceof ScriptBlock sb) {
                sb.handleDynamicInteract(player.level(), p.pos, player, InteractionHand.MAIN_HAND, p.face, p.ctrlHeld, p.shiftHeld);
            }
        });
        context.setPacketHandled(true);
    }
}
