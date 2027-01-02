package com.scriptcraft.registry;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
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
    public static final byte SPLIT_NONE = 0;
    /** Горизонтальное деление грани: на стенах (N/S/W/E) — низ (0) / верх (1) по Y=0.5; на UP/DOWN — север (0) / юг (1) по Z=0.5. */
    public static final byte SPLIT_H = 1;
    /** Вертикальное деление грани: на N/S/UP/DOWN — запад (0) / восток (1) по X=0.5; на W/E — север (0) / юг (1) по Z=0.5. */
    public static final byte SPLIT_V = 2;

    public static final ModelProperty<String> MIMIC_BLOCK = new ModelProperty<>();
    public static final ModelProperty<Integer> MIMIC_FACE = new ModelProperty<>();
    public static final ModelProperty<String[]> FACE_MIMICS = new ModelProperty<>();
    public static final ModelProperty<int[]> FACE_MIMIC_SRC = new ModelProperty<>();
    public static final ModelProperty<byte[]> FACE_SPLIT = new ModelProperty<>();
    public static final ModelProperty<String[]> FACE_MIMICS_2 = new ModelProperty<>();
    public static final ModelProperty<int[]> FACE_MIMIC_SRC_2 = new ModelProperty<>();
    public static final ModelProperty<Integer> PANE_MASK = new ModelProperty<>();
    public static final ModelProperty<Integer> ROLL_PROP = new ModelProperty<>();
    public static final ModelProperty<Integer> TEXTURE_TURNS_PROP = new ModelProperty<>();

    private String activeAnim = "";
    private int loopMode = -1; // -1 = из файла, 0 = once, 1 = loop, 2 = hold
    private float speed = 1.0f;
    private int animSerial = 0;

    private String mimicBlockId = "";
    // Два бита на мировую грань, в том же порядке, что faceMimics. Обе половины используют общий поворот.
    private int textureTurns;
    private transient boolean supportsTextureTurns = true;
    private int mimicFace = -1; // -1 = auto (все 6 граней источника), 0..5 = принудительная грань Direction
    private final String[] faceMimics = new String[]{"", "", "", "", "", ""};  // целая грань (split=0) ИЛИ половина 0 (split=1/2)
    private final int[] faceMimicSrc = new int[]{-1, -1, -1, -1, -1, -1};      // -1 = auto, 0..5 = принудительная грань источника
    private final byte[] faceSplit = new byte[]{0, 0, 0, 0, 0, 0};             // 0=целая, 1=горизонтально (низ/верх), 2=вертикально (лево/право)
    private final String[] faceMimics2 = new String[]{"", "", "", "", "", ""}; // половина 1 при split=1/2
    private final int[] faceMimicSrc2 = new int[]{-1, -1, -1, -1, -1, -1};
    private int dynamicSignal = -1; // -1 = по умолчанию из BlockDefinition

    /** Мировая ось, по которой режется грань {@code face} при режиме деления {@code splitMode} (SPLIT_H / SPLIT_V). */
    public static net.minecraft.core.Direction.Axis splitAxis(net.minecraft.core.Direction face, int splitMode) {
        if (splitMode == SPLIT_H) {
            return face.getAxis().isHorizontal() ? net.minecraft.core.Direction.Axis.Y : net.minecraft.core.Direction.Axis.Z;
        }
        return face.getAxis() == net.minecraft.core.Direction.Axis.X
                ? net.minecraft.core.Direction.Axis.Z : net.minecraft.core.Direction.Axis.X;
    }

    /** Возвращает индекс половины (0 или 1) по локальной точке попадания в блок [0..1]^3. */
    public static int halfFromHit(net.minecraft.core.Direction face, int splitMode, double lx, double ly, double lz) {
        net.minecraft.core.Direction.Axis ax = splitAxis(face, splitMode);
        double c = switch (ax) {
            case X -> lx;
            case Y -> ly;
            case Z -> lz;
        };
        return c < 0.5D ? 0 : 1;
    }
    private int dynamicCollision = -1; // -1 = по умолчанию из BlockDefinition, 0 = false, 1 = true
    private int roll = 0; // 0..3: крен/поворот вокруг оси блока (90° * roll)
    private long serverStartTick = -1L;
    private boolean animActiveServer = false;
    private transient boolean collidersEnsured = false;

    public transient long clientStartTick = -1L;
    public transient int clientLastSeenSerial = 0;
    /** Кэш проверки «закрашен ли хамелеон непрозрачным блоком» для мягких AO-теней стен ({@code -1} = не вычислено). */
    private transient byte opaqueMimicCache = -1;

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

    public int textureTurns() { return textureTurns; }

    /** На клиенте указывает, что сервер передал повороты граней и понимает пакет прокрутки. */
    public boolean supportsTextureTurns() { return supportsTextureTurns; }

    private int validTextureTurns(int packed) {
        int turns = packed & 0xfff;
        for (int i = 0; turns != 0 && i < 6; i++) {
            if (!isFaceTextured(i)) turns &= ~(3 << (i * 2));
        }
        return turns;
    }

    public void setTextureTurns(int packed) {
        int turns = validTextureTurns(packed);
        if (textureTurns == turns) return;
        textureTurns = turns;
        syncMimicChange();
    }

    /** Поворачивает рисунок окрашенной грани на указанное число четвертей оборота. */
    public boolean rotateTexture(int faceIdx, int steps) {
        if (faceIdx < 0 || faceIdx >= 6 || (steps & 3) == 0 || !isFaceTextured(faceIdx)) return false;
        int shift = faceIdx * 2;
        int next = ((textureTurns >>> shift) + steps) & 3;
        setTextureTurns((textureTurns & ~(3 << shift)) | (next << shift));
        return true;
    }

    public void setMimic(String blockId, int face) {
        String clean = blockId == null ? "" : blockId.strip();
        textureTurns = 0;
        this.mimicBlockId = clean;
        this.mimicFace = face < -1 || face > 5 ? -1 : face;
        java.util.Arrays.fill(this.faceMimics, "");
        java.util.Arrays.fill(this.faceMimicSrc, -1);
        java.util.Arrays.fill(this.faceSplit, SPLIT_NONE);
        java.util.Arrays.fill(this.faceMimics2, "");
        java.util.Arrays.fill(this.faceMimicSrc2, -1);
        syncMimicChange();
    }

    /** Заполняет текстурой только ещё НЕ покрашенные грани и незакрашенные половины разделённых граней. Возвращает true, если хоть что-то изменено. */
    public boolean fillUntexturedFaces(String blockId, int face) {
        String clean = blockId == null ? "" : blockId.strip();
        if (clean.isEmpty()) return false;
        int normFace = face < -1 || face > 5 ? -1 : face;
        if (!hasBaseMimic() && !hasAnyFaceMimic()) {
            this.mimicBlockId = clean;
            this.mimicFace = normFace;
            syncMimicChange();
            return true;
        }
        if (hasBaseMimic()) {
            return false;
        }
        boolean changed = false;
        for (int i = 0; i < 6; i++) {
            if (this.faceMimics[i].isEmpty()) {
                this.faceMimics[i] = clean;
                this.faceMimicSrc[i] = normFace;
                changed = true;
            }
            if (this.faceSplit[i] != SPLIT_NONE && this.faceMimics2[i].isEmpty()) {
                this.faceMimics2[i] = clean;
                this.faceMimicSrc2[i] = normFace;
                changed = true;
            }
        }
        if (changed) {
            syncMimicChange();
        }
        return changed;
    }

    private void expandBaseToFaces() {
        if (!hasBaseMimic()) return;
        for (int i = 0; i < 6; i++) {
            if (this.faceMimics[i].isEmpty()) {
                this.faceMimics[i] = this.mimicBlockId;
                this.faceMimicSrc[i] = this.mimicFace;
            }
            if (this.faceSplit[i] != SPLIT_NONE && this.faceMimics2[i].isEmpty()) {
                this.faceMimics2[i] = this.mimicBlockId;
                this.faceMimicSrc2[i] = this.mimicFace;
            }
        }
        this.mimicBlockId = "";
        this.mimicFace = -1;
    }

    /** Устанавливает (или сбрасывает, если blockId пустой) текстуру конкретной грани 0..5 целиком. */
    public void setFaceMimic(int faceIdx, String blockId, int srcFace) {
        if (faceIdx < 0 || faceIdx > 5) return;
        String clean = blockId == null ? "" : blockId.strip();
        int normSrc = srcFace < -1 || srcFace > 5 ? -1 : srcFace;
        if (clean.isEmpty()) {
            clearFaceMimic(faceIdx);
            return;
        }
        expandBaseToFaces();
        textureTurns &= ~(3 << (faceIdx * 2));
        this.faceSplit[faceIdx] = SPLIT_NONE;
        this.faceMimics[faceIdx] = clean;
        this.faceMimicSrc[faceIdx] = normSrc;
        this.faceMimics2[faceIdx] = "";
        this.faceMimicSrc2[faceIdx] = -1;
        syncMimicChange();
    }

    /** Устанавливает (или сбрасывает) текстуру одной из 2 половин грани 0..5 (splitMode: SPLIT_H / SPLIT_V, half: 0 / 1). */
    public void setFaceHalfMimic(int faceIdx, byte splitMode, int half, String blockId, int srcFace) {
        if (faceIdx < 0 || faceIdx > 5) return;
        String clean = blockId == null ? "" : blockId.strip();
        int normSrc = srcFace < -1 || srcFace > 5 ? -1 : srcFace;
        if (clean.isEmpty()) {
            clearFaceHalfMimic(faceIdx, half);
            return;
        }
        byte normSplit = (splitMode == SPLIT_V) ? SPLIT_V : SPLIT_H;
        expandBaseToFaces();
        if (this.faceSplit[faceIdx] == SPLIT_NONE) {
            String prevWhole = this.faceMimics[faceIdx];
            int prevWholeSrc = this.faceMimicSrc[faceIdx];
            this.faceSplit[faceIdx] = normSplit;
            // Если грань была целиком покрашена (при dynamic_replace: true) — сохраняем старую текстуру на второй половине!
            this.faceMimics[faceIdx] = prevWhole;
            this.faceMimicSrc[faceIdx] = prevWholeSrc;
            this.faceMimics2[faceIdx] = prevWhole;
            this.faceMimicSrc2[faceIdx] = prevWholeSrc;
        } else if (this.faceMimics[faceIdx].isEmpty() && this.faceMimics2[faceIdx].isEmpty()) {
            this.faceSplit[faceIdx] = normSplit;
        }
        if (half == 0) {
            this.faceMimics[faceIdx] = clean;
            this.faceMimicSrc[faceIdx] = normSrc;
        } else {
            this.faceMimics2[faceIdx] = clean;
            this.faceMimicSrc2[faceIdx] = normSrc;
        }
        syncMimicChange();
    }

    /** Очищает текстуру только одной грани 0..5 (включая обе половины), сохраняя остальные грани нетронутыми. */
    public void clearFaceMimic(int faceIdx) {
        if (faceIdx < 0 || faceIdx > 5) return;
        expandBaseToFaces();
        textureTurns &= ~(3 << (faceIdx * 2));
        this.faceSplit[faceIdx] = SPLIT_NONE;
        this.faceMimics[faceIdx] = "";
        this.faceMimicSrc[faceIdx] = -1;
        this.faceMimics2[faceIdx] = "";
        this.faceMimicSrc2[faceIdx] = -1;
        syncMimicChange();
    }

    /** Очищает только одну половину (0 или 1) грани 0..5; если грань была целой — делит её и очищает выбранную половину. */
    public void clearFaceHalfMimic(int faceIdx, int half) {
        if (faceIdx < 0 || faceIdx > 5) return;
        expandBaseToFaces();
        if (this.faceSplit[faceIdx] == SPLIT_NONE) {
            clearFaceMimic(faceIdx);
            return;
        }
        if (half == 0) {
            this.faceMimics[faceIdx] = "";
            this.faceMimicSrc[faceIdx] = -1;
        } else {
            this.faceMimics2[faceIdx] = "";
            this.faceMimicSrc2[faceIdx] = -1;
        }
        if (this.faceMimics[faceIdx].isEmpty() && this.faceMimics2[faceIdx].isEmpty()) {
            this.faceSplit[faceIdx] = SPLIT_NONE;
            textureTurns &= ~(3 << (faceIdx * 2));
        }
        syncMimicChange();
    }

    /** Полный сброс текстур блока и всех его граней. */
    public void clearAllMimics() {
        setMimic("", -1);
    }

    /**
     * Возвращает {@code true}, если блок-хамелеон закрашен хотя бы одной непрозрачной текстурой
     * (например бетон, камень, доски), а не стеклом/прозрачным блоком — чтобы стены из {@code texture_block}
     * отбрасывали мягкие ванильные AO-тени в углах помещений.
     */
    public boolean hasOpaqueMimic() {
        byte cached = this.opaqueMimicCache;
        if (cached >= 0) {
            return cached == 1;
        }
        String sample = this.mimicBlockId;
        if (sample == null || sample.isEmpty()) {
            for (int i = 0; i < 6; i++) {
                if (this.faceMimics[i] != null && !this.faceMimics[i].isEmpty()) {
                    sample = this.faceMimics[i];
                    break;
                }
                if (this.faceMimics2[i] != null && !this.faceMimics2[i].isEmpty()) {
                    sample = this.faceMimics2[i];
                    break;
                }
            }
        }
        boolean opaque = false;
        if (sample != null && !sample.isEmpty()) {
            net.minecraft.resources.ResourceLocation rl =
                    net.minecraft.resources.ResourceLocation.tryParse(sample.strip().toLowerCase(java.util.Locale.ROOT));
            if (rl != null) {
                Block b = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(rl);
                if (b != null && b != net.minecraft.world.level.block.Blocks.AIR) {
                    BlockState bs = b.defaultBlockState();
                    if (b instanceof ScriptBlock otherSb) {
                        opaque = otherSb.isOpaqueCube(bs) || (otherSb.isFullCubeGeom(bs) && otherSb.effectiveBlockLightBlock(bs) >= 15);
                    } else {
                        opaque = bs.canOcclude();
                    }
                }
            }
        }
        this.opaqueMimicCache = (byte) (opaque ? 1 : 0);
        return opaque;
    }

    private void syncMimicChange() {
        this.opaqueMimicCache = -1;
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

    public void syncToClients() {
        setChanged();
        if (this.level instanceof ServerLevel sl) {
            BlockState st = getBlockState();
            sl.sendBlockUpdated(this.worldPosition, st, st, Block.UPDATE_ALL);
            if (sl.captureBlockSnapshots) {
                if (sl.getServer() != null) {
                    BlockPos posCopy = this.worldPosition.immutable();
                    sl.getServer().execute(() -> {
                        if (sl.isLoaded(posCopy) && sl.getBlockEntity(posCopy) instanceof ScriptBlockEntity live) {
                            live.broadcastDataPacketNow(sl);
                        }
                    });
                }
            } else {
                broadcastDataPacketNow(sl);
            }
        }
    }

    private void broadcastDataPacketNow(ServerLevel sl) {
        if (isRemoved()) return;
        Packet<ClientGamePacketListener> pkt = getUpdatePacket();
        if (pkt == null) return;
        ChunkPos cp = new ChunkPos(this.worldPosition);
        for (ServerPlayer sp : sl.getChunkSource().chunkMap.getPlayers(cp, false)) {
            sp.connection.send(pkt);
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (this.level != null && this.level.isClientSide
                && (hasMimic() || this.roll != 0 || this.textureTurns != 0)) {
            requestModelDataUpdate();
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(),
                    Block.UPDATE_ALL | Block.UPDATE_IMMEDIATE);
        }
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt) {
        CompoundTag tag = pkt.getTag();
        if (tag != null) {
            load(tag);
            if (this.level != null && this.level.isClientSide) {
                requestModelDataUpdate();
                this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(),
                        Block.UPDATE_ALL | Block.UPDATE_IMMEDIATE);
            }
        }
    }

    @Override
    public void handleUpdateTag(CompoundTag tag) {
        load(tag);
        if (this.level != null && this.level.isClientSide
                && (hasMimic() || this.roll != 0 || this.textureTurns != 0)) {
            requestModelDataUpdate();
            this.level.sendBlockUpdated(this.worldPosition, getBlockState(), getBlockState(),
                    Block.UPDATE_ALL | Block.UPDATE_IMMEDIATE);
        }
    }

    public String activeAnim() { return activeAnim; }
    public int loopMode() { return loopMode; }
    public float speed() { return speed; }
    public int animSerial() { return animSerial; }

    public String mimicBlockId() { return mimicBlockId; }
    public int mimicFace() { return mimicFace; }
    public boolean hasBaseMimic() { return mimicBlockId != null && !mimicBlockId.isEmpty(); }
    public boolean hasAnyFaceMimic() {
        for (int i = 0; i < 6; i++) {
            if ((faceMimics[i] != null && !faceMimics[i].isEmpty())
                    || (faceMimics2[i] != null && !faceMimics2[i].isEmpty())) return true;
        }
        return false;
    }
    public boolean hasAnySplit() {
        for (int i = 0; i < 6; i++) {
            if (faceSplit[i] != SPLIT_NONE) return true;
        }
        return false;
    }
    public boolean hasMimic() { return hasBaseMimic() || hasAnyFaceMimic(); }
    public boolean isFaceTextured(int faceIdx) {
        if (hasBaseMimic()) return true;
        if (faceIdx < 0 || faceIdx >= 6) return false;
        if (faceSplit[faceIdx] != SPLIT_NONE) {
            return (faceMimics[faceIdx] != null && !faceMimics[faceIdx].isEmpty())
                    || (faceMimics2[faceIdx] != null && !faceMimics2[faceIdx].isEmpty());
        }
        return faceMimics[faceIdx] != null && !faceMimics[faceIdx].isEmpty();
    }
    public boolean isHalfTextured(int faceIdx, int half) {
        if (hasBaseMimic()) return true;
        if (faceIdx < 0 || faceIdx >= 6) return false;
        if (faceSplit[faceIdx] == SPLIT_NONE) {
            return faceMimics[faceIdx] != null && !faceMimics[faceIdx].isEmpty();
        }
        return half == 0
                ? (faceMimics[faceIdx] != null && !faceMimics[faceIdx].isEmpty())
                : (faceMimics2[faceIdx] != null && !faceMimics2[faceIdx].isEmpty());
    }
    public boolean areAllFacesTextured() {
        if (hasBaseMimic()) return true;
        for (int i = 0; i < 6; i++) {
            if (faceMimics[i] == null || faceMimics[i].isEmpty()) return false;
            if (faceSplit[i] != SPLIT_NONE && (faceMimics2[i] == null || faceMimics2[i].isEmpty())) return false;
        }
        return true;
    }
    public byte faceSplit(int faceIdx) {
        return (faceIdx >= 0 && faceIdx < 6) ? faceSplit[faceIdx] : SPLIT_NONE;
    }
    public String faceMimic(int faceIdx) {
        return (faceIdx >= 0 && faceIdx < 6 && faceMimics[faceIdx] != null) ? faceMimics[faceIdx] : "";
    }
    public int faceMimicSrc(int faceIdx) {
        return (faceIdx >= 0 && faceIdx < 6) ? faceMimicSrc[faceIdx] : -1;
    }
    public String faceMimic2(int faceIdx) {
        return (faceIdx >= 0 && faceIdx < 6 && faceMimics2[faceIdx] != null) ? faceMimics2[faceIdx] : "";
    }
    public int faceMimicSrc2(int faceIdx) {
        return (faceIdx >= 0 && faceIdx < 6) ? faceMimicSrc2[faceIdx] : -1;
    }
    public String effectiveFaceMimic(int faceIdx) {
        String fm = faceMimic(faceIdx);
        if (!fm.isEmpty()) return fm;
        String fm2 = faceMimic2(faceIdx);
        if (!fm2.isEmpty()) return fm2;
        return mimicBlockId == null ? "" : mimicBlockId;
    }
    public String firstNonEmptyMimic() {
        if (hasBaseMimic()) return mimicBlockId;
        for (int i = 0; i < 6; i++) {
            if (faceMimics[i] != null && !faceMimics[i].isEmpty()) return faceMimics[i];
            if (faceMimics2[i] != null && !faceMimics2[i].isEmpty()) return faceMimics2[i];
        }
        return "";
    }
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
        ModelData.Builder builder = ModelData.builder()
                .with(MIMIC_BLOCK, mimicBlockId)
                .with(MIMIC_FACE, mimicFace)
                .with(TEXTURE_TURNS_PROP, textureTurns)
                .with(PANE_MASK, paneMask)
                .with(ROLL_PROP, roll);
        if (hasAnyFaceMimic()) {
            builder.with(FACE_MIMICS, faceMimics.clone());
            builder.with(FACE_MIMIC_SRC, faceMimicSrc.clone());
        }
        if (hasAnySplit()) {
            builder.with(FACE_SPLIT, faceSplit.clone());
            builder.with(FACE_MIMICS_2, faceMimics2.clone());
            builder.with(FACE_MIMIC_SRC_2, faceMimicSrc2.clone());
        }
        return builder.build();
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
        for (int i = 0; i < 6; i++) {
            if (!faceMimics[i].isEmpty()) {
                tag.putString("ScFace" + i, faceMimics[i]);
                if (faceMimicSrc[i] >= 0) {
                    tag.putInt("ScFaceSrc" + i, faceMimicSrc[i]);
                }
            }
            if (faceSplit[i] != SPLIT_NONE) {
                tag.putByte("ScSplit" + i, faceSplit[i]);
                if (!faceMimics2[i].isEmpty()) {
                    tag.putString("ScFaceB" + i, faceMimics2[i]);
                    if (faceMimicSrc2[i] >= 0) {
                        tag.putInt("ScFaceSrcB" + i, faceMimicSrc2[i]);
                    }
                }
            }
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
        if (textureTurns != 0) tag.putInt("ScTextureTurns", textureTurns);
    }

    @Override
    public void load(CompoundTag tag) {
        String prevMimic = this.mimicBlockId;
        int prevFace = this.mimicFace;
        int prevRoll = this.roll;
        int prevTurns = textureTurns;
        String[] prevFaces = this.faceMimics.clone();
        int[] prevSrcs = this.faceMimicSrc.clone();
        byte[] prevSplits = this.faceSplit.clone();
        String[] prevFaces2 = this.faceMimics2.clone();
        int[] prevSrcs2 = this.faceMimicSrc2.clone();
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
        boolean facesChanged = false;
        for (int i = 0; i < 6; i++) {
            this.faceMimics[i] = tag.getString("ScFace" + i);
            this.faceMimicSrc[i] = tag.contains("ScFaceSrc" + i) ? tag.getInt("ScFaceSrc" + i) : -1;
            byte sp = tag.contains("ScSplit" + i) ? tag.getByte("ScSplit" + i) : SPLIT_NONE;
            this.faceSplit[i] = (sp == SPLIT_H || sp == SPLIT_V) ? sp : SPLIT_NONE;
            this.faceMimics2[i] = tag.getString("ScFaceB" + i);
            this.faceMimicSrc2[i] = tag.contains("ScFaceSrcB" + i) ? tag.getInt("ScFaceSrcB" + i) : -1;
            if (!this.faceMimics[i].equals(prevFaces[i]) || this.faceMimicSrc[i] != prevSrcs[i]
                    || this.faceSplit[i] != prevSplits[i]
                    || !this.faceMimics2[i].equals(prevFaces2[i]) || this.faceMimicSrc2[i] != prevSrcs2[i]) {
                facesChanged = true;
            }
        }
        this.dynamicSignal = tag.contains("ScSignal") ? tag.getInt("ScSignal") : -1;
        this.dynamicCollision = tag.contains("ScCollision") ? tag.getInt("ScCollision") : -1;
        this.roll = tag.contains("ScRoll") ? Math.floorMod(tag.getInt("ScRoll"), 4) : 0;
        supportsTextureTurns = true;
        textureTurns = tag.contains("ScTextureTurns", net.minecraft.nbt.Tag.TAG_INT)
                ? validTextureTurns(tag.getInt("ScTextureTurns")) : 0;
        this.opaqueMimicCache = -1;

        if (this.level != null && this.level.isClientSide
                && (!this.mimicBlockId.equals(prevMimic) || this.mimicFace != prevFace || facesChanged
                        || this.roll != prevRoll || textureTurns != prevTurns)) {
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
        for (int i = 0; i < 6; i++) {
            if (!faceMimics[i].isEmpty()) {
                tag.putString("ScFace" + i, faceMimics[i]);
                if (faceMimicSrc[i] >= 0) {
                    tag.putInt("ScFaceSrc" + i, faceMimicSrc[i]);
                }
            }
            if (faceSplit[i] != SPLIT_NONE) {
                tag.putByte("ScSplit" + i, faceSplit[i]);
                if (!faceMimics2[i].isEmpty()) {
                    tag.putString("ScFaceB" + i, faceMimics2[i]);
                    if (faceMimicSrc2[i] >= 0) {
                        tag.putInt("ScFaceSrcB" + i, faceMimicSrc2[i]);
                    }
                }
            }
        }
        if (dynamicSignal >= 0) {
            tag.putInt("ScSignal", dynamicSignal);
        }
        if (dynamicCollision >= 0) {
            tag.putInt("ScCollision", dynamicCollision);
        }
        // Всегда передаём ScRoll и ScTextureTurns, чтобы update-тег никогда не был пустым (иначе
        // ClientboundBlockEntityDataPacket заменяет его на null и клиенты не получают сброс камуфляжа).
        tag.putInt("ScRoll", roll);
        tag.putInt("ScTextureTurns", textureTurns);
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
