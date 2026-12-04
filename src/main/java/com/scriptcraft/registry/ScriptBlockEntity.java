package com.scriptcraft.registry;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import org.jetbrains.annotations.NotNull;

/**
 * Универсальная блок-сущность ScriptCraft:
 * - хранит активную 3D Geo-анимацию, режим повтора и скорость;
 * - хранит камуфляж (mimicBlockId + mimicFace) для динамических блоков-хамелеонов (dynamic: true);
 * - хранит динамическое переопределение сигнала редстоуна (dynamicSignal = -1 -> брать из define block).
 */
public class ScriptBlockEntity extends BlockEntity {
    public static final ModelProperty<String> MIMIC_BLOCK = new ModelProperty<>();
    public static final ModelProperty<Integer> MIMIC_FACE = new ModelProperty<>();
    public static final ModelProperty<Integer> PANE_MASK = new ModelProperty<>();
    public static final ModelProperty<Integer> ROLL_PROP = new ModelProperty<>();

    private String activeAnim = "";
    private int loopMode = 0; // 0 = once, 1 = loop, 2 = hold
    private float speed = 1.0f;
    private int animSerial = 0;

    private String mimicBlockId = "";
    private int mimicFace = -1; // -1 = auto (все 6 граней источника), 0..5 = принудительная грань Direction
    private int dynamicSignal = -1; // -1 = по умолчанию из BlockDefinition
    private int dynamicCollision = -1; // -1 = по умолчанию из BlockDefinition, 0 = false, 1 = true
    private int roll = 0; // 0..3: крен/поворот вокруг оси блока (90° * roll)

    public transient long clientStartTick = -1L;
    public transient int clientLastSeenSerial = 0;

    public ScriptBlockEntity(BlockPos pos, BlockState state) {
        super(ScriptRegistries.SCRIPT_BLOCK_ENTITY.get(), pos, state);
    }

    public void triggerAnimation(String animName, int loop, float animSpeed) {
        this.activeAnim = animName == null ? "" : animName;
        this.loopMode = loop;
        this.speed = Math.max(0.05f, animSpeed);
        this.animSerial++;
        syncToClients();
    }

    public void applyClientSync(String animName, int loop, float animSpeed) {
        this.activeAnim = animName == null ? "" : animName;
        this.loopMode = loop;
        this.speed = Math.max(0.05f, animSpeed);
        this.animSerial++;
        this.clientLastSeenSerial = this.animSerial;
        this.clientStartTick = this.level != null ? this.level.getGameTime() : 0L;
    }

    public void setMimic(String blockId, int face) {
        this.mimicBlockId = blockId == null ? "" : blockId.strip();
        this.mimicFace = face < -1 || face > 5 ? -1 : face;
        syncToClients();
        if (this.level != null && this.level.isClientSide) {
            requestModelDataUpdate();
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(),
                    Block.UPDATE_ALL | Block.UPDATE_IMMEDIATE);
        }
    }

    public void setDynamicSignal(int signal) {
        int clamped = signal < 0 ? -1 : Math.min(15, signal);
        if (this.dynamicSignal == clamped) return;
        this.dynamicSignal = clamped;
        syncToClients();
        if (this.level != null && !this.level.isClientSide) {
            this.level.updateNeighborsAt(this.worldPosition, getBlockState().getBlock());
        }
    }

    public void setDynamicCollision(int collision) {
        int clamped = collision < 0 ? -1 : (collision == 0 ? 0 : 1);
        if (this.dynamicCollision == clamped) return;
        this.dynamicCollision = clamped;
        syncToClients();
    }

    public void setRoll(int roll) {
        int norm = Math.floorMod(roll, 4);
        if (this.roll == norm) return;
        this.roll = norm;
        syncToClients();
        if (this.level != null && this.level.isClientSide) {
            requestModelDataUpdate();
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(),
                    Block.UPDATE_ALL | Block.UPDATE_IMMEDIATE);
        }
    }

    private void syncToClients() {
        setChanged();
        if (this.level != null && !this.level.isClientSide) {
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    public String activeAnim() { return activeAnim; }
    public int loopMode() { return loopMode; }
    public float speed() { return speed; }
    public int animSerial() { return animSerial; }

    public String mimicBlockId() { return mimicBlockId; }
    public int mimicFace() { return mimicFace; }
    public boolean hasMimic() { return mimicBlockId != null && !mimicBlockId.isEmpty(); }
    public int dynamicSignal() { return dynamicSignal; }
    public int dynamicCollision() { return dynamicCollision; }
    public int roll() { return roll; }

    @NotNull
    @Override
    public ModelData getModelData() {
        int paneMask = ScriptBlockShapes.computePaneMask(this.level, this.worldPosition);
        if (!hasMimic()) {
            return ModelData.builder()
                    .with(PANE_MASK, paneMask)
                    .with(ROLL_PROP, roll)
                    .build();
        }
        return ModelData.builder()
                .with(MIMIC_BLOCK, mimicBlockId)
                .with(MIMIC_FACE, mimicFace)
                .with(PANE_MASK, paneMask)
                .with(ROLL_PROP, roll)
                .build();
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (!activeAnim.isEmpty()) {
            tag.putString("ScAnim", activeAnim);
            tag.putInt("ScLoop", loopMode);
            tag.putFloat("ScSpeed", speed);
            tag.putInt("ScSerial", animSerial);
        }
        if (!mimicBlockId.isEmpty()) {
            tag.putString("ScMimic", mimicBlockId);
            tag.putInt("ScFace", mimicFace);
        }
        if (dynamicSignal >= 0) {
            tag.putInt("ScSignal", dynamicSignal);
        }
        if (dynamicCollision >= 0) {
            tag.putInt("ScCollision", dynamicCollision);
        }
        if (roll != 0) {
            tag.putInt("ScRoll", roll);
        }
    }

    @Override
    public void load(CompoundTag tag) {
        String prevMimic = this.mimicBlockId;
        int prevFace = this.mimicFace;
        int prevRoll = this.roll;
        super.load(tag);
        this.activeAnim = tag.getString("ScAnim");
        this.loopMode = tag.getInt("ScLoop");
        this.speed = tag.contains("ScSpeed") ? tag.getFloat("ScSpeed") : 1.0f;
        this.animSerial = tag.getInt("ScSerial");
        this.mimicBlockId = tag.getString("ScMimic");
        this.mimicFace = tag.contains("ScFace") ? tag.getInt("ScFace") : -1;
        this.dynamicSignal = tag.contains("ScSignal") ? tag.getInt("ScSignal") : -1;
        this.dynamicCollision = tag.contains("ScCollision") ? tag.getInt("ScCollision") : -1;
        this.roll = tag.contains("ScRoll") ? Math.floorMod(tag.getInt("ScRoll"), 4) : 0;

        if (this.level != null && this.level.isClientSide
                && (!this.mimicBlockId.equals(prevMimic) || this.mimicFace != prevFace || this.roll != prevRoll)) {
            requestModelDataUpdate();
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(),
                    Block.UPDATE_ALL | Block.UPDATE_IMMEDIATE);
        }
    }

    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = super.getUpdateTag();
        tag.putString("ScAnim", activeAnim);
        tag.putInt("ScLoop", loopMode);
        tag.putFloat("ScSpeed", speed);
        tag.putInt("ScSerial", animSerial);
        tag.putString("ScMimic", mimicBlockId);
        tag.putInt("ScFace", mimicFace);
        if (dynamicSignal >= 0) {
            tag.putInt("ScSignal", dynamicSignal);
        }
        if (dynamicCollision >= 0) {
            tag.putInt("ScCollision", dynamicCollision);
        }
        tag.putInt("ScRoll", roll);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public AABB getRenderBoundingBox() {
        return new AABB(this.worldPosition).inflate(16.0D);
    }
}
