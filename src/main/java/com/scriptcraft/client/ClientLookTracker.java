package com.scriptcraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.scriptcraft.entity.ScriptFakeNpcEntity;
import com.scriptcraft.entity.ScriptGeoEntity;
import com.scriptcraft.hud.HudEntry;
import com.scriptcraft.hud.LookFilter;
import com.scriptcraft.network.LookReportPacket;
import com.scriptcraft.network.LookSyncPacket;
import com.scriptcraft.network.ModNetwork;
import com.scriptcraft.registry.Bindings;
import com.scriptcraft.registry.ScriptGeoColliderEntity;
import com.scriptcraft.screen.ScreenAnim;
import com.scriptcraft.screen.ScreenElement;
import com.scriptcraft.screen.ScreenMeta;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Клиентский трекер взгляда и мгновенный 0ms рендерер Look-HUD (v1.5.4):
 * - проверяет прицел раз в 2 клиентских тика ТОЛЬКО если есть Look-HUD или {@code on look at/away};
 * - отправляет пакет на сервер СТРОГО при смене цели (с дебаунсом 60мс — 0 пакетов, пока смотришь на одну цель!);
 * - рисует Look-HUD (как на экране, так и в 3D-проекции над целью {@code above_target}) с плавными
 *   {@code enter_anim}/{@code exit_anim} и живой подстановкой клиентских плейсхолдеров {@code %target_*%}.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientLookTracker {

    private static final long LOST_GRACE_MS = 160L;

    private static final class ActiveRule {
        final LookSyncPacket.ClientRule rule;
        List<HudEntry> liveEntries;
        boolean visible = false;
        long exitStartedMs = 0L;
        long matchStartedMs = 0L;
        long lastMatchedMs = 0L;
        String matchedFingerprint = "";
        String matchedTargetId = "";
        String syncedFingerprint = "";
        boolean everSynced = false;
        boolean needsInitialReplay = false;

        ActiveRule(LookSyncPacket.ClientRule rule) {
            this.rule = rule;
            this.liveEntries = rule.entries();
        }
    }

    private static final class HitSnap {
        byte kind = LookFilter.TARGET_NONE;
        int bx, by, bz;
        int entityId = -1;
        String npcId = "";
        String locKey = "";
        String world = "";
        String targetId = "";
        String parentBlockId = "";
        String targetName = "";
        String entityType = "";
        String facing = "";
        double hitX, hitY, hitZ;
        double anchorX, anchorY, anchorZ;
        double distance;
        double hp, maxHp;
        String fingerprint = "none";
    }

    private static boolean trackEvents = false;
    private static double eventRange = 6.0;
    private static List<LookFilter> locationHotspots = List.of();
    private static final Map<String, ActiveRule> RULES = new LinkedHashMap<>();

    private static HitSnap currentHit = new HitSnap();
    private static String lastSentFingerprint = "none";
    private static long lastSentMs = 0L;
    private static int tickCounter = 0;

    private ClientLookTracker() {
    }

    public static void clear() {
        trackEvents = false;
        eventRange = 6.0;
        locationHotspots = List.of();
        RULES.clear();
        currentHit = new HitSnap();
        lastSentFingerprint = "none";
        lastSentMs = 0L;
    }

    public static void onSync(LookSyncPacket pkt) {
        if (pkt.op() == LookSyncPacket.OP_CONFIG) {
            boolean configChanged = (trackEvents != pkt.trackEvents())
                    || (Math.abs(eventRange - Math.max(4.0, Math.min(32.0, pkt.eventRange()))) > 0.01)
                    || (RULES.size() != pkt.rules().size());
            trackEvents = pkt.trackEvents();
            eventRange = Math.max(4.0, Math.min(32.0, pkt.eventRange()));
            locationHotspots = pkt.locationHotspots();
            Map<String, ActiveRule> next = new LinkedHashMap<>();
            for (LookSyncPacket.ClientRule r : pkt.rules()) {
                String k = r.groupId().toLowerCase(Locale.ROOT);
                ActiveRule prev = RULES.get(k);
                ActiveRule ar = new ActiveRule(r);
                if (prev != null) {
                    // Сохраняем состояние активного HUD, чтобы повторный OP_CONFIG никогда не вызывал моргание!
                    ar.visible = prev.visible;
                    ar.exitStartedMs = prev.exitStartedMs;
                    ar.matchStartedMs = prev.matchStartedMs;
                    ar.lastMatchedMs = prev.lastMatchedMs;
                    ar.matchedFingerprint = prev.matchedFingerprint;
                    ar.matchedTargetId = prev.matchedTargetId;
                    if (!prev.syncedFingerprint.isEmpty() && prev.syncedFingerprint.equals(currentHit.fingerprint)) {
                        ar.syncedFingerprint = prev.syncedFingerprint;
                        ar.liveEntries = prev.liveEntries;
                    }
                    ar.needsInitialReplay = prev.needsInitialReplay;
                } else {
                    configChanged = true;
                }
                next.put(k, ar);
            }
            RULES.clear();
            RULES.putAll(next);
            if (configChanged) {
                lastSentFingerprint = "force_resync";
            }
        } else if (pkt.op() == LookSyncPacket.OP_UPDATE_GROUP) {
            ActiveRule ar = RULES.get(pkt.groupId().toLowerCase(Locale.ROOT));
            if (ar != null) {
                String fp = pkt.targetFingerprint() == null ? "" : pkt.targetFingerprint();
                // Игнорируем запоздавший ответ от уже сменившейся цели, чтобы не подменить данные нового игрока старыми!
                if (!fp.isEmpty() && !fp.equals(currentHit.fingerprint) && !fp.equals(ar.matchedFingerprint)) {
                    return;
                }
                String resolvedFp = fp.isEmpty() ? currentHit.fingerprint : fp;
                ar.liveEntries = pkt.updatedEntries();
                ar.syncedFingerprint = resolvedFp;
                ar.everSynced = true;
                if (ar.needsInitialReplay && ar.visible) {
                    ar.needsInitialReplay = false;
                    UiAnimEngine.replayScope("lookhud:" + ar.rule.groupId());
                }
            }
        } else if (pkt.op() == LookSyncPacket.OP_REMOVE_GROUP) {
            String k = pkt.groupId().toLowerCase(Locale.ROOT);
            ActiveRule removed = RULES.remove(k);
            if (removed != null) {
                UiAnimEngine.clearScreenStates("lookhud:" + removed.rule.groupId());
            }
        }
    }

    /** Вызывается в ClientTickEvent.END каждый тик (20 Гц, <0.02мс). При отсутствии правил/событий стоит 0 CPU. */
    public static void tick(Minecraft mc) {
        if (!trackEvents && RULES.isEmpty()) return;
        tickCounter++;
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;

        double maxRange = trackEvents ? eventRange : 4.0;
        List<LookFilter> allLocs = new ArrayList<>(locationHotspots);
        for (ActiveRule ar : RULES.values()) {
            if (ar.rule.filter().range() > maxRange) maxRange = ar.rule.filter().range();
            if (LookFilter.KIND_LOCATION.equals(ar.rule.filter().kind())) {
                allLocs.add(ar.rule.filter());
            }
        }
        maxRange = Math.max(0.5, Math.min(32.0, maxRange));

        HitSnap snap = performRaycast(mc, p, maxRange, allLocs);
        currentHit = snap;

        long now = System.currentTimeMillis();
        boolean anyServerRuleMatched = false;
        boolean forceImmediateReport = false;
        for (ActiveRule ar : RULES.values()) {
            boolean match = ar.rule.filter().matches(
                    snap.kind, snap.targetId, snap.parentBlockId, snap.targetName,
                    snap.world, snap.hitX, snap.hitY, snap.hitZ, snap.distance);
            if (match) {
                ar.lastMatchedMs = now;
                boolean wasHidden = !ar.visible;
                boolean switchedTarget = !snap.fingerprint.equals(ar.matchedFingerprint);
                boolean sameMultiBlock = !wasHidden && snap.kind == LookFilter.TARGET_BLOCK
                        && !snap.targetId.isEmpty() && snap.targetId.equals(ar.matchedTargetId);

                if (wasHidden || switchedTarget) {
                    ar.visible = true;
                    ar.exitStartedMs = 0L;
                    ar.matchedFingerprint = snap.fingerprint;
                    ar.matchedTargetId = snap.targetId;
                    if (wasHidden) {
                        ar.matchStartedMs = now;
                        ar.needsInitialReplay = true;
                    }
                    if (ar.rule.needsServerRefresh()) {
                        boolean smoothBlockSwap = !wasHidden && snap.kind == LookFilter.TARGET_BLOCK && ar.everSynced;
                        if (wasHidden || (!sameMultiBlock && !smoothBlockSwap)) {
                            // При первом появлении или переходе на ДРУГУЮ сущность ждём свежие переменные без мелькания старых
                            if (!snap.fingerprint.equals(ar.syncedFingerprint)) {
                                ar.syncedFingerprint = "";
                                ar.matchStartedMs = now;
                                ar.liveEntries = ar.rule.entries();
                                forceImmediateReport = true;
                            } else if (wasHidden) {
                                ar.needsInitialReplay = false;
                                UiAnimEngine.replayScope("lookhud:" + ar.rule.groupId());
                            }
                        } else if (smoothBlockSwap) {
                            // Ломание / перевод взгляда на соседний блок: НЕ прячем HUD, плавно запрашиваем обновление с сервера!
                            forceImmediateReport = true;
                        } else {
                            // Соседняя ячейка того же многоблока (например geo_collider двери) — обновляем тихо без моргания!
                            ar.syncedFingerprint = snap.fingerprint;
                        }
                    } else if (wasHidden) {
                        ar.needsInitialReplay = false;
                        UiAnimEngine.replayScope("lookhud:" + ar.rule.groupId());
                    }
                }
                if (ar.rule.needsServerRefresh()) {
                    anyServerRuleMatched = true;
                }
            } else if (ar.visible) {
                // Короткий гистерезис 160мс защищает от моргания при 1-пиксельном дрожании прицела на движущемся игроке
                if (now - ar.lastMatchedMs >= LOST_GRACE_MS) {
                    ar.visible = false;
                    ar.exitStartedMs = now;
                    ar.matchedFingerprint = "";
                    ar.matchedTargetId = "";
                    ar.everSynced = false;
                    ar.needsInitialReplay = false;
                } else if (ar.rule.needsServerRefresh()) {
                    anyServerRuleMatched = true;
                }
            }
        }

        // Отправляем отчёт на сервер при смене цели или новом совпадении серверного Look-HUD.
        // Для игроков/сущностей/NPC, выхода из цели и совпавших Look-HUD — МГНОВЕННО (0мс задержки),
        // лёгкий 40мс троттлинг остаётся только при быстром ведении по несовпадающим блокам рельефа!
        boolean needReport = trackEvents || anyServerRuleMatched || (!"none".equals(lastSentFingerprint) && hasAnyServerRule());
        boolean changed = !snap.fingerprint.equals(lastSentFingerprint);
        boolean highPriority = forceImmediateReport
                || snap.kind == LookFilter.TARGET_PLAYER
                || snap.kind == LookFilter.TARGET_NPC
                || snap.kind == LookFilter.TARGET_ENTITY
                || snap.kind == LookFilter.TARGET_LOCATION
                || snap.kind == LookFilter.TARGET_NONE;
        if (needReport && (forceImmediateReport || (changed && (highPriority || now - lastSentMs >= 40L)))) {
            lastSentFingerprint = snap.fingerprint;
            lastSentMs = now;
            ModNetwork.sendToServer(new LookReportPacket(
                    snap.kind, snap.bx, snap.by, snap.bz, snap.entityId,
                    snap.npcId, snap.locKey, snap.hitX, snap.hitY, snap.hitZ, snap.distance
            ));
        }
    }

    private static boolean hasAnyServerRule() {
        for (ActiveRule ar : RULES.values()) {
            if (ar.rule.needsServerRefresh()) return true;
        }
        return false;
    }

    private static HitSnap performRaycast(Minecraft mc, LocalPlayer p, double maxRange, List<LookFilter> locFilters) {
        HitSnap s = new HitSnap();
        s.world = mc.level.dimension().location().toString();
        Vec3 eye = p.getEyePosition(1.0f);
        Vec3 look = p.getViewVector(1.0f);
        Vec3 end = eye.add(look.scale(maxRange));

        // 1. Рейкаст блоков: COLLIDER для проверки преград перед игроками/сущностями (трава/цветы/ковры не мешают!),
        //    OUTLINE — для точного выбора блоков (кнопки, таблички, рычаги, трава)
        BlockHitResult solidHit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        double entitySightDistSq = maxRange * maxRange;
        if (solidHit.getType() == HitResult.Type.BLOCK) {
            entitySightDistSq = eye.distanceToSqr(solidHit.getLocation());
        }
        BlockHitResult bHit = mc.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        double bestDistSq = maxRange * maxRange;
        boolean hasBlock = bHit.getType() == HitResult.Type.BLOCK;
        if (hasBlock) {
            bestDistSq = eye.distanceToSqr(bHit.getLocation());
        }

        // 2. Рейкаст сущностей (игроки, NPC, мобы) с мягким хитбоксом 0.30
        AABB box = p.getBoundingBox().expandTowards(look.scale(maxRange)).inflate(1.0);
        EntityHitResult eHit = ProjectileUtil.getEntityHitResult(
                mc.level, p, eye, end, box,
                e -> !e.isSpectator() && e.isPickable() && e.isAlive(),
                0.30f);
        if (eHit != null && eHit.getEntity() != null) {
            double edSq = eye.distanceToSqr(eHit.getLocation());
            if (edSq <= entitySightDistSq + 0.15) {
                Entity e = eHit.getEntity();
                s.entityId = e.getId();
                s.hitX = eHit.getLocation().x;
                s.hitY = eHit.getLocation().y;
                s.hitZ = eHit.getLocation().z;
                s.anchorX = e.getX();
                s.anchorY = e.getY() + e.getBbHeight() + 0.45;
                s.anchorZ = e.getZ();
                s.distance = Math.sqrt(edSq);
                if (e instanceof LivingEntity le) {
                    s.hp = Math.round(le.getHealth() * 10.0) / 10.0;
                    s.maxHp = Math.round(le.getMaxHealth() * 10.0) / 10.0;
                }
                if (e instanceof Player pl) {
                    s.kind = LookFilter.TARGET_PLAYER;
                    s.entityType = "minecraft:player";
                    s.targetName = pl.getGameProfile().getName();
                    s.targetId = s.targetName;
                } else if (e instanceof ScriptFakeNpcEntity npc) {
                    s.kind = LookFilter.TARGET_NPC;
                    s.entityType = "scriptcraft:fake_npc";
                    s.npcId = npc.getNpcId();
                    s.targetId = npc.getNpcId().isEmpty() ? "npc" : npc.getNpcId();
                    s.targetName = npc.hasCustomName() ? npc.getCustomName().getString() : s.targetId;
                } else {
                    s.kind = LookFilter.TARGET_ENTITY;
                    if (e instanceof ScriptGeoEntity geo && !geo.getDefId().isBlank()) {
                        s.entityType = geo.getDefId();
                    } else {
                        ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
                        s.entityType = key == null ? "minecraft:entity" : key.toString();
                    }
                    s.targetId = s.entityType;
                    s.targetName = e.getDisplayName().getString();
                }
                s.fingerprint = "E:" + s.kind + ":" + s.entityId;
                return s;
            }
        }

        // 3. Проверка зарегистрированных location-хотспотов (если луч проходит сквозь сферу точки раньше блока)
        if (!locFilters.isEmpty()) {
            double bestLocDist = Math.sqrt(bestDistSq);
            LookFilter matchedLoc = null;
            for (LookFilter lf : locFilters) {
                if (!LookFilter.worldMatches(lf.world(), s.world)) continue;
                Vec3 center = new Vec3(lf.locX(), lf.locY(), lf.locZ());
                Vec3 toC = center.subtract(eye);
                double proj = toC.dot(look);
                if (proj < 0 || proj > Math.min(lf.range(), bestLocDist)) continue;
                Vec3 closest = eye.add(look.scale(proj));
                if (closest.distanceToSqr(center) <= lf.locRadius() * lf.locRadius()) {
                    bestLocDist = proj;
                    matchedLoc = lf;
                }
            }
            if (matchedLoc != null) {
                s.kind = LookFilter.TARGET_LOCATION;
                s.locKey = matchedLoc.locationKey();
                s.targetId = s.locKey;
                s.targetName = String.format(Locale.ROOT, "%.1f %.1f %.1f", matchedLoc.locX(), matchedLoc.locY(), matchedLoc.locZ());
                s.hitX = matchedLoc.locX();
                s.hitY = matchedLoc.locY();
                s.hitZ = matchedLoc.locZ();
                s.anchorX = matchedLoc.locX();
                s.anchorY = matchedLoc.locY() + 0.65;
                s.anchorZ = matchedLoc.locZ();
                s.distance = bestLocDist;
                s.fingerprint = "L:" + s.locKey;
                return s;
            }
        }

        // 4. Блок
        if (hasBlock) {
            BlockPos bp = bHit.getBlockPos();
            BlockState st = mc.level.getBlockState(bp);
            if (!st.isAir()) {
                s.kind = LookFilter.TARGET_BLOCK;
                s.bx = bp.getX();
                s.by = bp.getY();
                s.bz = bp.getZ();
                s.hitX = bHit.getLocation().x;
                s.hitY = bHit.getLocation().y;
                s.hitZ = bHit.getLocation().z;
                s.anchorX = bp.getX() + 0.5;
                s.anchorY = bp.getY() + 1.15;
                s.anchorZ = bp.getZ() + 0.5;
                s.distance = Math.sqrt(bestDistSq);
                String logical = Bindings.Snapshot.logicalBlockId(st.getBlock());
                s.targetId = logical;
                s.targetName = st.getBlock().getName().getString();
                if (st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
                    s.facing = st.getValue(BlockStateProperties.HORIZONTAL_FACING).getSerializedName();
                } else if (st.hasProperty(BlockStateProperties.FACING)) {
                    s.facing = st.getValue(BlockStateProperties.FACING).getSerializedName();
                }
                BlockEntity be = mc.level.getBlockEntity(bp);
                if (be instanceof ScriptGeoColliderEntity col) {
                    String parent = col.parentBlockId();
                    if (parent != null && !parent.isBlank()) {
                        s.parentBlockId = parent;
                        s.targetId = parent;
                    }
                    String pf = col.parentFacing();
                    if (pf != null && !pf.isBlank()) {
                        s.facing = pf;
                    }
                }
                s.fingerprint = "B:" + s.bx + "," + s.by + "," + s.bz + ":" + s.targetId;
                return s;
            }
        }

        return s;
    }

    /** Рендерит активные (и плавно исчезающие) Look-HUD поверх HUD. Вызывается из ClientHud.renderLayer. */
    public static void renderLookHuds(GuiGraphics g, Font font, int sw, int sh) {
        if (RULES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null) return;

        long now = System.currentTimeMillis();
        long nowNs = System.nanoTime();
        HitSnap snap = currentHit;
        Map<String, String> clientPh = buildClientPlaceholders(snap);

        for (ActiveRule ar : RULES.values()) {
            boolean exiting = false;
            long exitElapsed = 0L;
            ScreenAnim grpAnim = ar.rule.groupAnim();
            if (!ar.visible) {
                if (ar.exitStartedMs <= 0L) continue;
                int outMs = grpAnim != null && !grpAnim.exitAnim().isEmpty() ? Math.max(80, grpAnim.outMs()) : 200;
                exitElapsed = now - ar.exitStartedMs;
                if (exitElapsed >= outMs) {
                    ar.exitStartedMs = 0L;
                    continue;
                }
                exiting = true;
            }

            float projDx = 0f, projDy = 0f;
            if (ar.rule.filter().aboveTarget() && snap.kind != LookFilter.TARGET_NONE) {
                double oy = Float.isNaN(ar.rule.filter().worldOffsetY())
                        ? snap.anchorY
                        : (snap.hitY + ar.rule.filter().worldOffsetY());
                float[] proj = ClientHud.projectWorldToScreen(snap.anchorX, oy, snap.anchorZ, sw, sh);
                if (proj == null) continue;
                projDx = proj[0] - sw * 0.5f;
                projDy = proj[1] - sh * 0.5f;
            }

            String scope = "lookhud:" + ar.rule.groupId();
            UiAnimEngine.setActiveScope(scope);

            UiAnimEngine.Transform grpTr = UiAnimEngine.Transform.IDENTITY;
            if (grpAnim != null && !grpAnim.isEmpty()) {
                UiAnimEngine.AnimConfig gCfg = new UiAnimEngine.AnimConfig(
                        "", grpAnim.enterAnim(), grpAnim.exitAnim().isEmpty() ? "fade_out" : grpAnim.exitAnim(),
                        grpAnim.idleAnim(), grpAnim.inMs(), grpAnim.outMs(), 130, 0, grpAnim.amp(), grpAnim.ease());
                grpTr = UiAnimEngine.compute(scope + ":_grp", gCfg, false, exiting, exitElapsed, now, nowNs);
            } else if (exiting) {
                float a = Math.max(0f, 1f - exitElapsed / 200f);
                grpTr = new UiAnimEngine.Transform(0f, 0f, 1f, 1f, 1f, 0f, a, 0f, 1f, 0f, 1f);
            }

            boolean pendingServer = ar.rule.needsServerRefresh()
                    && (ar.syncedFingerprint.isEmpty() || (!ar.matchedFingerprint.isEmpty() && !ar.matchedFingerprint.equals(ar.syncedFingerprint)));
            if (pendingServer) {
                // Ждём ~15–50мс первого ответа сервера с реальными переменными цели — НОЛЬ мелькания сырых %{var}%!
                // При плавном переходе между блоками (everSynced && TARGET_BLOCK) не скрываем уже показанный HUD.
                boolean blockKeepVisible = ar.everSynced && snap.kind == LookFilter.TARGET_BLOCK && !ar.syncedFingerprint.isEmpty();
                if (exiting && ar.syncedFingerprint.isEmpty()) continue;
                if (!exiting && !blockKeepVisible && (now - ar.matchStartedMs) < 280L) continue;
            }
            float z = 0f;
            for (HudEntry entry : ar.liveEntries) {
                if (!entry.visible()) continue;
                ScreenElement rawEl = entry.element();
                ScreenElement el = rawEl.format(s -> applyClientPlaceholders(s, clientPh, pendingServer));
                UiAnimEngine.AnimConfig cfg = UiAnimEngine.AnimConfig.from(el);
                String elId = ScreenMeta.elementId(el);
                String key = scope + ":" + (elId.isEmpty() ? entry.id() : elId);
                UiAnimEngine.Transform uiTr = UiAnimEngine.compute(key, cfg, false, exiting, exitElapsed, now, nowNs);

                float alpha = uiTr.alpha() * grpTr.alpha();
                if (alpha <= 0.005f) continue;

                int[] eb = ElementRenderer.elementBounds(font, el, sw, sh);
                float cx = eb[0] + eb[2] * 0.5f;
                float cy = eb[1] + eb[3] * 0.5f;

                g.pose().pushPose();
                g.pose().translate(projDx + grpTr.dx(), projDy + grpTr.dy(), z);
                if (grpTr.hasMatrix()) {
                    UiAnimEngine.applyMatrix(g, grpTr, sw * 0.5f, sh * 0.5f);
                }
                if (uiTr.hasMatrix()) {
                    UiAnimEngine.applyMatrix(g, uiTr, cx, cy);
                }
                boolean pushedA = alpha < 0.995f;
                if (pushedA) {
                    ElementRenderer.setAlphaMultiplier(alpha);
                    RenderSystem.enableBlend();
                    RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
                }
                ElementRenderer.render(g, font, el, sw, sh, -9999, -9999, 0);
                if (!cfg.idleAnim().isEmpty()) {
                    UiAnimEngine.drawPostOverlay(g, "", cfg.idleAnim(), ScreenMeta.isNanoVg(el),
                            eb[0], eb[1], eb[2], eb[3], el.layout().color(), uiTr, nowNs, ElementRenderer.drawsItem(el));
                }
                if (pushedA) {
                    ElementRenderer.setAlphaMultiplier(1f);
                    RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                }
                g.pose().popPose();
                z = Math.min(z + (ElementRenderer.drawsItem(el) ? ElementRenderer.ITEM_Z_STEP : ElementRenderer.LAYER_Z_STEP), 250f);
            }
            UiAnimEngine.clearActiveScope();
        }
    }

    private static Map<String, String> buildClientPlaceholders(HitSnap s) {
        Map<String, String> ph = new HashMap<>();
        String kind = LookFilter.kindName(s.kind);
        ph.put("%target_kind%", kind);
        ph.put("%target_id%", s.targetId);
        ph.put("%target_name%", s.targetName);
        ph.put("%target%", s.kind == LookFilter.TARGET_PLAYER ? s.targetName
                : (s.kind == LookFilter.TARGET_NPC ? s.npcId : s.targetId));
        ph.put("%target_type%", s.entityType);
        ph.put("%target_npc%", s.npcId);
        ph.put("%target_hp%", fmt(s.hp));
        ph.put("%target_max_hp%", fmt(s.maxHp));
        ph.put("%target_distance%", fmt(s.distance));
        ph.put("%distance%", fmt(s.distance));
        ph.put("%target_x%", String.format(Locale.ROOT, "%.1f", s.hitX));
        ph.put("%target_y%", String.format(Locale.ROOT, "%.1f", s.hitY));
        ph.put("%target_z%", String.format(Locale.ROOT, "%.1f", s.hitZ));
        ph.put("%target_block%", s.targetId);
        ph.put("%block%", s.targetId);
        ph.put("%parent_block%", s.parentBlockId.isEmpty() ? s.targetId : s.parentBlockId);
        ph.put("%target_facing%", s.facing);
        ph.put("%facing%", s.facing);
        return ph;
    }

    private static String applyClientPlaceholders(String raw, Map<String, String> ph, boolean scrubUnresolved) {
        if (raw == null || raw.isEmpty()) return "";
        if (raw.indexOf('%') < 0 && (!scrubUnresolved || raw.indexOf('{') < 0)) return raw;
        if (raw.charAt(0) == '\u0001') {
            ScreenMeta m = ScreenMeta.unpack(raw);
            String extra = ScreenMeta.packedExtraTags(raw);
            return ScreenMeta.pack(m.id(), m.keepOpen(), m.hotkey(), m.hidden(),
                    replaceAll(m.tooltip(), ph, scrubUnresolved), extra, replaceAll(m.rawAction(), ph, false));
        }
        return replaceAll(raw, ph, scrubUnresolved);
    }

    private static String replaceAll(String text, Map<String, String> ph, boolean scrubUnresolved) {
        if (text == null || text.isEmpty()) return "";
        if (text.indexOf('%') < 0 && (!scrubUnresolved || text.indexOf('{') < 0)) return text;
        String out = text;
        if (out.indexOf('%') >= 0) {
            for (var e : ph.entrySet()) {
                if (out.contains(e.getKey())) {
                    out = out.replace(e.getKey(), e.getValue());
                }
            }
        }
        if (scrubUnresolved) {
            // Пока летит ответ сервера, вычищаем и %...%, и голые {переменные} — никогда не мелькают в UI
            if (out.indexOf('%') >= 0) {
                out = out.replaceAll("%\\{[^{}]+}%", "").replaceAll("%[^%\\n]{1,64}%", "");
            }
            if (out.indexOf('{') >= 0) {
                out = out.replaceAll("\\{[^{}\\n]{1,64}}", "");
            }
        }
        return out;
    }

    private static String fmt(double d) {
        if (Math.abs(d - Math.rint(d)) < 0.05) return Long.toString(Math.round(d));
        return String.format(Locale.ROOT, "%.1f", d);
    }
}
