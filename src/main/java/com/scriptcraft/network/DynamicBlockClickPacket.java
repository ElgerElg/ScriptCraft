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
 * Клиент -> сервер: ПКМ по динамическому блоку-хамелеону с модификаторами Ctrl / Alt
 * и локальными координатами попадания на грани (0..1).
 * - Ctrl + ПКМ: покраска конкретной грани целиком;
 * - Alt + ПКМ: разделение грани на 2 половины по горизонтали (верх/низ или север/юг) и покраска наведённой половины;
 * - Alt + Ctrl + ПКМ: разделение грани на 2 половины по вертикали (лево/право) и покраска наведённой половины;
 * - Shift + Ctrl/Alt + ПКМ пустой рукой: сброс конкретной грани или конкретной половины грани.
 */
public record DynamicBlockClickPacket(
        BlockPos pos, Direction face,
        boolean ctrlHeld, boolean shiftHeld, boolean altHeld,
        float hitX, float hitY, float hitZ
) {
    public static void encode(DynamicBlockClickPacket p, FriendlyByteBuf buf) {
        buf.writeBlockPos(p.pos);
        buf.writeByte(p.face.get3DDataValue());
        int flags = (p.ctrlHeld ? 1 : 0) | (p.shiftHeld ? 2 : 0) | (p.altHeld ? 4 : 0);
        buf.writeByte(flags);
        buf.writeFloat(p.hitX);
        buf.writeFloat(p.hitY);
        buf.writeFloat(p.hitZ);
    }

    public static DynamicBlockClickPacket decode(FriendlyByteBuf buf) {
        BlockPos pos = buf.readBlockPos();
        Direction face = Direction.from3DDataValue(buf.readByte() & 7);
        int flags = buf.readByte() & 0xFF;
        float hx = buf.readFloat();
        float hy = buf.readFloat();
        float hz = buf.readFloat();
        return new DynamicBlockClickPacket(pos, face, (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0, hx, hy, hz);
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
                sb.handleDynamicInteract(player.level(), p.pos, player, InteractionHand.MAIN_HAND,
                        p.face, p.ctrlHeld, p.shiftHeld, p.altHeld, p.hitX, p.hitY, p.hitZ);
            }
        });
        context.setPacketHandled(true);
    }
}
