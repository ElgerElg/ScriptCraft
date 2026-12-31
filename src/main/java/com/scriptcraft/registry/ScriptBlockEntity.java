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
    private int loopMode = -1; // -1 = из файла, 0 = once, 1 = loop, 2 = hold
    private float speed = 1.0f;
    private int animSerial = 0;

    private String mimicBlockId = "";
    private int mimicFace = -1; // -1 = auto (все 6 граней источника), 0..5 = принудительная грань Direction
    private int dynamicSignal = -1; // -1 = по умолчанию из BlockDefinition
    private int dynamicCollision = -1; // -1 = по умолчанию из BlockDefinition, 0 = false, 1 = true
    private int roll = 0; // 0..3: крен/поворот вокруг оси блока (90° * roll)
    private long serverStartTick = -1L;
    private boolean animActiveServer = false;
    private transient boolean collidersEnsured = false;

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
        if (this.level != null) {
            this.serverStartTick = this.level.getGameTime();
            this.animActiveServer = !this.activeAnim.isEmpty();
            if (!this.level.isClientSide && !this.activeAnim.isEmpty()
                    && getBlockState().getBlock() instanceof ScriptBlock sb) {
                var def = sb.definition();
                if (def != null && def.hitboxOnAnimate() && def.isGeo()) {
                    sb.placeGeoColliders(this.level, this.worldPosition, getBlockState(), def);
                    this.collidersEnsured = true;
                }
            }
        }
        syncToClients();
    }

    public void applyClientSync(String animName, int loop, float animSpeed) {
        this.activeAnim = animName == null ? "" : animName;
        this.loopMode = loop;
        this.speed = Math.max(0.05f, animSpeed);
        this.animSerial++;
        this.clientLastSeenSerial = this.animSerial;
        long now = this.level != null ? this.level.getGameTime() : 0L;
        this.clientStartTick = now;
        this.serverStartTick = now;
    }

    public long serverStartTick() { return serverStartTick; }
    public boolean animActiveServer() { return animActiveServer; }

    /**
     * Возвращает текущий кадр анимированного хитбокса блока (если включён {@code hitbox_on_animate: true}).
     * Поддерживает удержание на последнем кадре ({@code hold} / {@code "loop": "hold_on_last_frame"}),
     * бесконечный цикл ({@code loop} / {@code "loop": true}) и фоновую {@code idle_animation}!
     */
    @org.jetbrains.annotations.Nullable
    public GeoHitboxExtractor.ModelLayout currentFrameLayout(com.scriptcraft.script.parser.BlockDefinition def,
                                                             BlockState state, long gameTime) {
        if (def == null || !def.hitboxOnAnimate() || !def.isGeo()) {
            return null;
        }
        net.minecraft.core.Direction facing = def.rotatable() && state.hasProperty(ScriptBlock.FACING)
                ? state.getValue(ScriptBlock.FACING) : net.minecraft.core.Direction.NORTH;

        if (activeAnim != null && !activeAnim.isEmpty()) {
            GeoHitboxExtractor.AnimatedLayout al = GeoHitboxExtractor.animatedLayoutFor(def, activeAnim, facing, roll, speed);
            if (al != null) {
                long start = (level != null && level.isClientSide && clientStartTick >= 0) ? clientStartTick : serverStartTick;
                float elapsed;
                if (start < 0) {
                    elapsed = al.isHold(loopMode) ? al.totalTicks() : (float) gameTime;
                } else {
                    elapsed = Math.max(0f, (float) (gameTime - start));
                }
                if (!al.isFinishedOnce(elapsed, loopMode)) {
                    return al.frameAt(elapsed, loopMode);
                }
            }
        }
        // Если активная анимация не задана (или однократная once завершилась) — проверяем idle_animation
        if (def.idleAnimation() != null && !def.idleAnimation().isBlank()) {
            GeoHitboxExtractor.AnimatedLayout idleAl = GeoHitboxExtractor.animatedLayoutFor(def, def.idleAnimation(), facing, roll, 1.0f);
            if (idleAl != null) {
                int idleMode = idleAl.defaultLoop() == CommonGeoAnimSampler.LoopType.LOOP ? 1 : 2;
                return idleAl.frameAt(Math.max(0f, (float) gameTime), idleMode);
            }
        }
        return null;
    }

    /**
     * Лёгкий серверный тикер ТОЛЬКО для блоков с {@code hitbox_on_animate: true}:
     * пока идёт анимация (или цикл / idle_animation), плавно выталкивает сущности из движущихся створок (как поршень),
     * чтобы не застревали, а при остановке на последнем кадре (hold) уходит в сон без потери твёрдого хитбокса последнего кадра!
     */
    public static void serverTick(net.minecraft.world.level.Level level, BlockPos pos, BlockState state, ScriptBlockEntity be) {
        if (level.isClientSide) return;
        if (!(state.getBlock() instanceof ScriptBlock sb)) return;
        com.scriptcraft.script.parser.BlockDefinition def = sb.definition();
        if (def == null || !def.hitboxOnAnimate() || !def.isGeo()) {
            be.animActiveServer = false;
            return;
        }
        if (!be.collidersEnsured) {
            be.collidersEnsured = true;
            sb.placeGeoColliders(level, pos, state, def);
        }

        net.minecraft.core.Direction facing = def.rotatable() && state.hasProperty(ScriptBlock.FACING)
                ? state.getValue(ScriptBlock.FACING) : net.minecraft.core.Direction.NORTH;
        long now = level.getGameTime();

        // 1. Активная триггерная анимация
        if (be.animActiveServer && !be.activeAnim.isEmpty()) {
            GeoHitboxExtractor.AnimatedLayout al = GeoHitboxExtractor.animatedLayoutFor(def, be.activeAnim, facing, be.roll, be.speed);
            if (al == null) {
                be.animActiveServer = false;
                return;
            }
            long start = be.serverStartTick >= 0 ? be.serverStartTick : now;
            float elapsed = Math.max(0f, (float) (now - start));
            GeoHitboxExtractor.ModelLayout frame = al.frameAt(elapsed, be.loopMode);
            pushEntitiesOut(level, pos, frame.originShape());
            for (var e : frame.neighborCells().entrySet()) {
                pushEntitiesOut(level, pos.offset(e.getKey()), e.getValue());
            }
            if (!al.isLoop(be.loopMode) && elapsed >= al.totalTicks() + 1) {
                // В режиме hold / hold_on_last_frame анимация замирает на последнем кадре:
                // тикер засыпает (0 нагрузки), а currentFrameLayout() продолжает возвращать последний кадр!
                be.animActiveServer = false;
            }
            return;
        }

        // 2. Если активная анимация не играет (или once завершилась) — поддерживаем цикличный idle_animation
        boolean activeHolding = false;
        if (!be.activeAnim.isEmpty()) {
            GeoHitboxExtractor.AnimatedLayout al = GeoHitboxExtractor.animatedLayoutFor(def, be.activeAnim, facing, be.roll, be.speed);
            if (al != null) {
                if (al.isLoop(be.loopMode)) {
                    be.animActiveServer = true;
                    return;
                }
                activeHolding = al.isHold(be.loopMode);
            }
        }
        if (!activeHolding && def.idleAnimation() != null && !def.idleAnimation().isBlank()) {
            GeoHitboxExtractor.AnimatedLayout idleAl = GeoHitboxExtractor.animatedLayoutFor(def, def.idleAnimation(), facing, be.roll, 1.0f);
            if (idleAl != null && idleAl.defaultLoop() == CommonGeoAnimSampler.LoopType.LOOP) {
                GeoHitboxExtractor.ModelLayout frame = idleAl.frameAt((float) now, 1);
                pushEntitiesOut(level, pos, frame.originShape());
                for (var e : frame.neighborCells().entrySet()) {
                    pushEntitiesOut(level, pos.offset(e.getKey()), e.getValue());
                }
            }
        }
    }

    private static void pushEntitiesOut(net.minecraft.world.level.Level level, BlockPos cellPos,
                                        net.minecraft.world.phys.shapes.VoxelShape shape) {
        if (shape == null || shape.isEmpty()) return;
        AABB cellWorld = new AABB(cellPos);
        java.util.List<net.minecraft.world.entity.Entity> ents =
                level.getEntities((net.minecraft.world.entity.Entity) null, cellWorld,
                        e -> !e.isSpectator() && !e.noPhysics && e.isAlive());
        if (ents.isEmpty()) return;
        for (AABB localBox : shape.toAabbs()) {
            AABB wb = localBox.move(cellPos);
            for (net.minecraft.world.entity.Entity ent : ents) {
                AABB eb = ent.getBoundingBox();
                if (!eb.intersects(wb)) continue;
                double pushLeft = eb.maxX - wb.minX;
                double pushRight = wb.maxX - eb.minX;
                double pushBack = eb.maxZ - wb.minZ;
                double pushFwd = wb.maxZ - eb.minZ;
                double pushUp = wb.maxY - eb.minY;
                double minX = Math.min(pushLeft, pushRight);
                double minZ = Math.min(pushBack, pushFwd);
                double minHoriz = Math.min(minX, minZ);
                if (pushUp > 0.0 && pushUp <= 0.75 && pushUp <= minHoriz + 0.05) {
                    ent.move(net.minecraft.world.entity.MoverType.PISTON, new net.minecraft.world.phys.Vec3(0, pushUp + 0.02, 0));
                    ent.setOnGround(true);
                    ent.resetFallDistance();
                } else {
                    double dx = 0, dz = 0;
                    if (minX < minZ) {
                        dx = pushLeft < pushRight ? -(pushLeft + 0.03) : (pushRight + 0.03);
                    } else {
                        dz = pushBack < pushFwd ? -(pushBack + 0.03) : (pushFwd + 0.03);
                    }
                    ent.move(net.minecraft.world.entity.MoverType.PISTON, new net.minecraft.world.phys.Vec3(dx, 0, dz));
                }
            }
        }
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
        boolean isPane = getBlockState().getBlock() instanceof ScriptBlock sb && sb.isPaneFast();
        if (!hasMimic() && roll == 0 && !isPane) {
            return ModelData.EMPTY;
        }
        int paneMask = isPane ? ScriptBlockShapes.computePaneMask(this.level, this.worldPosition) : (2 | 8);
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
            tag.putLong("ScStartTick", serverStartTick);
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
        this.loopMode = tag.contains("ScLoop") ? tag.getInt("ScLoop") : -1;
        this.speed = tag.contains("ScSpeed") ? tag.getFloat("ScSpeed") : 1.0f;
        this.animSerial = tag.getInt("ScSerial");
        this.serverStartTick = tag.contains("ScStartTick") ? tag.getLong("ScStartTick") : -1L;
        if (this.serverStartTick >= 0 && this.clientStartTick < 0) {
            this.clientStartTick = this.serverStartTick;
            this.clientLastSeenSerial = this.animSerial;
        }
        if ((this.level == null || !this.level.isClientSide) && !this.activeAnim.isEmpty()) {
            this.animActiveServer = true;
        }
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
        if (!activeAnim.isEmpty()) {
            tag.putString("ScAnim", activeAnim);
            tag.putInt("ScLoop", loopMode);
            tag.putFloat("ScSpeed", speed);
            tag.putInt("ScSerial", animSerial);
            if (serverStartTick >= 0) {
                tag.putLong("ScStartTick", serverStartTick);
            }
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
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public AABB getRenderBoundingBox() {
        if (getBlockState().getBlock() instanceof ScriptBlock sb) {
            if (!sb.isGeoFast()) {
                return new AABB(this.worldPosition);
            }
            var def = sb.fastDefinition();
            double inflate = def != null ? Math.max(4.0D, Math.min(20.0D, def.geoScale() * 6.0D)) : 8.0D;
            return new AABB(this.worldPosition).inflate(inflate);
        }
        return new AABB(this.worldPosition);
    }
}
