/*
 * ScriptCraft — данные документации (синтаксис языка).
 * Подключается обычным <script>, поэтому сайт работает и с GitHub Pages, и открытым как файл (file://).
 *
 * Как добавить запись: скопируйте любую запись ниже и поменяйте поля.
 *   id       — уникальный, латиница/цифры/дефис (используется в ссылке #id)
 *   category — один из ключей categories ниже
 *   name     — { ru, en } короткое название
 *   syntax   — массив шаблонов: <цель>, <число>, "текст", [необязательное], a|b — варианты
 *   desc     — { ru, en } описание (можно `код` в обратных кавычках)
 *   example  — пример кода на языке ScriptCraft (несколько строк — через \n или в `...`)
 *   since    — версия мода, с которой работает
 *   related  — id связанных записей
 * Проверка: node docs/check.js
 */
window.SC_DOCS = window.SC_DOCS || {};
window.SC_DOCS.syntax = {
  version: "1.5.9",
  releases: {
    "1.5.9": {
      "eff-entity-visibility": {
        ru: "Добавлена полная система скрытия и показа неймтегов (имён над головой) и теней игроков и любых сущностей: `hide|show nametag|shadow|nametag and shadow [of <цель>] [from|for <зритель|all players>]`, массовые формы `hide|show all [player] nametags|shadows`, сброс `reset nametag|shadow [of <цель>]`, условия `nametag|shadow of <цель> is [not] hidden|visible [for <зритель>]`, сетевая синхронизация `EntityVisibilityPacket` и клиентская отсечка в `RenderNameTagEvent` и `EntityRenderDispatcherMixin` (без влияния на цветное RGB-освещение).",
        en: "Added a full nametag and shadow visibility system for players and entities: `hide|show nametag|shadow|nametag and shadow [of <target>] [from|for <viewer|all players>]`, bulk forms `hide|show all [player] nametags|shadows`, `reset nametag|shadow [of <target>]`, conditions `nametag|shadow of <target> is [not] hidden|visible [for <viewer>]`, `EntityVisibilityPacket` sync, and client hooks in `RenderNameTagEvent` and `EntityRenderDispatcherMixin` (without affecting colored RGB lighting)."
      },
      "screen-world-pip-camera": {
        ru: "Исправлены глобальные баги зеркал и камер 3D-экранов: снят искусственный потолок 12 FPS у неподвижных зеркал и поднят лимит частоты до **60 FPS** (`fps 1..60`), поднят лимит FBO-разрешения до **1024×1024** (`cam_res`/`res`, включая `set mirror|camera of world screen` и однострочные `create world screen ... mirror res 512x512`), а при приседании игрока (`Shift`) виртуальная камера зеркала больше не приседает вместе с игроком — персонаж реалистично приседает в устойчивом отражении. В Редакторе GUI/HUD/3D-экранов Studio элементы CCTV и Mirror объединены в единый объект **«Перспектива» (`perspective`)** с живым 3D-предпросмотром на холсте и полными настройками (камера / зеркало, `Авто` / `Смещение` / `Точка`, `📍`, `FOV`, `FPS 1..60`, `Res`, `Dist`, фильтры), а однострочные `create world screen ... mirror|camera` (без `:`) теперь корректно отображаются в Выборе фич и открываются в 3D-редакторе.",
        en: "Fixed global 3D screen mirror & camera bugs: removed the artificial 12 FPS stationary mirror cap and raised the FPS limit to **60 FPS** (`fps 1..60`), raised FBO resolution limit to **1024x1024** (`cam_res`/`res`, including `set mirror|camera of world screen` and one-line `create world screen ... mirror res 512x512`), and decoupled mirror camera height from player crouch (`Shift`) so your character crouches realistically inside a rock-steady mirror. In Studio's GUI/HUD/3D Editor, CCTV and Mirror are unified into **Perspective (`perspective`)** with a live 3D canvas preview and full controls (Camera / Mirror, Auto / Offset / Point, `📍`, FOV, FPS 1..60, Res, Dist, filters), and standalone one-line `create world screen ... mirror|camera` declarations (without `:`) now appear properly in the Feature Picker and open in the 3D Screen Editor."
      },
      "studio-live-linter": {
        ru: "Усовершенствовано контекстное Tab-автодополнение ресурсов и синтаксиса в Studio: теперь предложения ресурсов **строго фильтруются по контексту и типу файла** (`play sound`/`click_sound`/`sound:` — ТОЛЬКО звуки `.ogg` и `SoundEvent`, `texture:`/`image`/`sprite:`/`decal` — ТОЛЬКО `.png`, `model:` — модели `.geo.json`/`.json`, `anim_file:`/`animation:` — `.animation.json`, `play animation` — анимации игрока, `font:` — шрифты, `give`/`item` — предметы/блоки). Обновлён визуал всплывающего окна автодополнения (NanoVG-карточка до 520px, плавная бегущая строка на длинных путях и отдельная нижняя панель с полным необрезанным путём/синтаксисом и описанием выбранного пункта при листании стрелками `↑↓`) и добавлен весь новый синтаксис v1.5.8–1.5.9.",
        en: "Upgraded Studio's context-aware resource & syntax Tab autocomplete: resource suggestions are now **strictly filtered by command context and asset type** (`play sound`/`click_sound`/`sound:` only suggests `.ogg` & sound events, `texture:`/`image`/`sprite:`/`decal` only `.png` textures, `model:` only `.geo.json`/`.json` models, `anim_file:`/`animation:` only `.animation.json`, `play animation` only player animations, `font:` only fonts, `give`/`item` only items/blocks). Redesigned the autocomplete popup (up to 520px NanoVG card, smooth horizontal marquee on overflowing selected rows, and a bottom full-path detail preview banner showing the untruncated path/syntax and full description while navigating with `↑↓`) and added all v1.5.8–1.5.9 syntax."
      },
      "studio-universal-editor": {
        ru: "Улучшен редактор сущностей **«Мобы / Geo Сущности»** (`define entity` с GeckoLib-моделями, анимациями, 3D-превью, счётчиком костей/клипов и кнопкой **«✨ Авто-клипы»** для автозаполнения `idle`/`walk`/`attack`/`death`/`spawn` из `.animation.json`). Исправлен баг сканирования `define patrol` и `define ai`, из-за которого создание маршрута или профиля ИИ закрывало редактор при том, что код уже был записан в скрипт.",
        en: "Enhanced the **Mobs / Geo Entities** feature editor (`define entity` with GeckoLib models, animations, live 3D preview, bone/clip indicator, and **“✨ Auto-clips”** button to auto-map `idle`/`walk`/`attack`/`death`/`spawn` clips from `.animation.json`). Fixed the `define patrol` & `define ai` scanner bug that caused the editor to drop/close newly created patrols or AI profiles even though their code was written into the script."
      },
      "struct-define-ai-patrol": {
        ru: "Исправлен и прокачан визуальный редактор AI-путей (`define patrol`) и профилей ИИ (`define ai`): создание маршрута больше не закрывает окно редактора; добавлены кнопки `+Пост` (текущая позиция + взгляд + 3с), `⇄` (разворот пути), отображение длины маршрута в метрах и стрелки направления на 2D-карте и в 3D-мире, настройка паузы новых точек клавишами `[`/`]` или `Shift+Колесо` прямо в 3D-камере, а в редактор профиля ИИ добавлена кнопка **«📍 Задать путь в 3D»** для мгновенного создания/редактирования 3D-маршрута в мире.",
        en: "Fixed and upgraded the visual AI Patrol Path (`define patrol`) and AI Profile (`define ai`) editors: creating a patrol no longer closes the editor window; added `+Post` (current position + look + 3s wait), `⇄` reverse route order, total route length in meters, directional arrows on both the 2D top-down map and 3D world preview, `[`/`]` and `Shift+Scroll` wait-time control inside 3D Free-Cam, plus a one-click **“📍 Pick 3D Path”** button right inside the AI Profile editor."
      },
      "struct-define-block": {
        ru: "Глобально починены освещение, тени и затенение кастомных блоков в корне (`BlockStateBaseMixin` + `LightEngineMixin` + `DynamicBakedModel`): обычные полнокубные блоки без `full` и `block_light` теперь работают 1-в-1 как ванильный камень/бетон (динамические `canOcclude` и `isSolidRender`, полноценные AO-тени в углах, нулевые протечки `15 sky`), закрашенные полнокубные хамелеоны (`texture_block` с `block_light: true`) тоже отбрасывают мягкие угловые тени без X-ray багов, а у неполных 3D-моделей/клиньев/ступеней/плит `block_light: true` (`sky`) полностью блокирует небесный свет (`15`), оставляя блочный свет комнаты (`1`), чтобы внутренние грани не чернели (для жёсткой блокировки обоих каналов добавлен `block_light: solid`). В `DynamicBakedModel` добавлены двухуровневая авто-подтяжка микро-дрейфа границ Blockbench (`±0.002` и `±0.0045` по внешней нормали — устраняет тёмное затенение треугольных блоков у стен и пола без схлопывания тонких пластин) и пересчёт реальной нормали/направления потолочных и вертикальных 45°-граней после `roll` (сохраняя напольные рампы яркими `UP`). В `GeoHitboxExtractor` повышен порог выступа в соседние клетки (`0.03` блока), чтобы модели с `auto_hitbox: true` не создавали фантомных коллайдеров в соседних блоках. Также исправлена синхронизация освещения, цветного света и атмосферы регионов после смерти/респавна.",
        en: "Fixed custom block lighting, shadows, and shading at the root (`BlockStateBaseMixin` + `LightEngineMixin` + `DynamicBakedModel`): ordinary full-cube blocks without `full` or `block_light` now behave 1:1 like vanilla stone/concrete (dynamic `canOcclude` & `isSolidRender`, full smooth corner AO shadows, zero `15 sky` leaks), painted full-cube chameleons (`texture_block` with `block_light: true`) cast crisp corner AO shadows with zero X-ray glitches, and on non-full 3D models/wedges/stairs/slabs `block_light: true` (`sky`) blocks 100% of SkyLight (`15`) while preserving room BlockLight (`1`) so internal stepped faces never turn pitch-black (use `block_light: solid` to force `15/15` blackout on non-full models). `DynamicBakedModel` now performs two-level Blockbench boundary snapping (`±0.002` general and `±0.0045` along outward face normals, eliminating dark shading on triangular blocks against walls and floors without collapsing thin plates) and recomputes true rotated normals/facing for sloped ceiling and vertical 45-degree quads after `roll` (while keeping upward floor ramps bright `UP`). `GeoHitboxExtractor` also ignores sub-half-pixel model overshoots (`< 0.03` block) for neighbor cells so `auto_hitbox: true` wedges never spawn phantom colliders blocking adjacent placement. Also fixed lighting, colored-light, spotlight, and region atmosphere resync after death/respawn."
      },
      "struct-dynamic-blocks": {
        ru: "Добавлен поворот текстуры окрашенной грани на 90° через **Shift + колёсико мыши** (с сохранением `ScTextureTurns` и поддержкой 45°-клиньев по обеим осям ступенчатого хитбокса), исправлена сетевая мультиплеерная синхронизация поворотов/камуфляжа/сброса для всех игроков (протокол `49`, прямая рассылка `ClientboundBlockEntityDataPacket` и обновление `ModelData` при `onLoad`/`onDataPacket`). Копирование **СКМ (Pick Block)** теперь полностью сохраняет все оси (`BlockStateTag`: `facing`, `part`), `ScRoll`, `ScTextureTurns` и все грани/половины, ставится тем же поворотом независимо от взгляда игрока (с проверкой коллизии повёрнутого хитбокса) и мгновенно синхронизируется всем игрокам. Обычный **Shift + ПКМ** по текстурированным блокам убран (не перехватывается — можно свободно ставить блоки вприсядку; точечный сброс грани/половины остаётся на `Shift + Ctrl + ПКМ` и `Shift + Alt + ПКМ` пустой рукой).",
        en: "Added 90-degree per-face texture rotation via **Shift + mouse wheel** (persisted in `ScTextureTurns` with dual-axis 45-degree wedge hitbox support) and fixed multiplayer replication of texture turns, camouflage, and resets for all tracking players (protocol `49`, direct `ClientboundBlockEntityDataPacket` broadcast, and client `ModelData` refresh on `onLoad`/`onDataPacket`). **Pick Block (Middle-Click)** now preserves every axis (`BlockStateTag`: `facing`, `part`), `ScRoll`, `ScTextureTurns`, and all per-face/split-half textures, places identically regardless of player look direction (checking collision against the actual rolled hitbox), and syncs immediately to all players. Plain **Shift + RMB** interception on textured blocks has been removed so players can sneak-place freely (targeted face/half clearing remains on `Shift + Ctrl + RMB` and `Shift + Alt + RMB` with an empty hand)."
      },
      "cmd-relight": {
        ru: "Добавлена серверная команда `/sc relight [радиус|all]` (по умолчанию радиус `8` чанков вокруг игрока, допустимо `1..24` или `all` для всех загруженных чанков измерения) и автоматический плавный пересчёт освещения загруженных чанков с кастомными блоками при `/sc reload` и `/sc reload resources`: перестраивает `ChunkSkyLightSources`, вычищает залипший `15 sky` под крышами через ванильный `checkBlock` (аналог переустановки потолка через WorldEdit без изменения блоков и без подвисаний), сохраняет исправленный свет в `.mca` и рассылает `ClientboundLightUpdatePacket` игрокам.",
        en: "Added server command `/sc relight [radius|all]` (default radius `8` chunks around the executor, range `1..24`, or `all` for every loaded chunk in the current dimension) plus automatic smooth relighting of loaded custom-block chunks on `/sc reload` and `/sc reload resources`: rebuilds `ChunkSkyLightSources`, clears stale `15 sky` beneath roofs via vanilla `checkBlock` (equivalent to breaking & restoring ceilings with WorldEdit without touching blocks or lagging the server), saves the fixed light to `.mca`, and broadcasts `ClientboundLightUpdatePacket` to tracking players."
      },
      "eff-spotlight": {
        ru: "Исправлен краш клиента `IllegalStateException: Already building!` в `ClientSpotlights.renderWorld`, возникавший при активном прожекторе/фонарике, когда в кадре не рисовалось ни одного поверхностного квада (заменены небезопасные вызовы `BufferBuilder.discard()` на `tess.end()` в обоих проходах и на `endOrDiscardIfEmpty()` в защитных сбросах `ElementRenderer`/`NanoVgEngine`).",
        en: "Fixed client crash `IllegalStateException: Already building!` in `ClientSpotlights.renderWorld` when an active spotlight emitted zero surface quads (replaced unsafe `BufferBuilder.discard()` calls with `tess.end()` in both passes and `endOrDiscardIfEmpty()` in defensive guards across `ElementRenderer` and `NanoVgEngine`)."
      }
    },
    "1.5.8": {
      "eff-rotation-body": {
        ru: "Добавлена полная линейка команд и выражений управления поворотом головы и тела: `set pitch / yaw / body yaw / head yaw of <цель> to <N>`, `set rotation of <цель> to yaw <Y> pitch <P> [keep_body]` (с поддержкой притяжательных форм `player's pitch/yaw/body yaw`), `align body of <цель> [to <yaw>]`, `lock body of <цель> [to <yaw>]` / `unlock body of <цель>`, а также выражения `body yaw of <цель>` и `head yaw of <цель>`. Глобально исправлен ванильный перекрут тела (`yBodyRot`) при телепортации в локацию с `yaw`/`pitch` и при запуске анимаций игрока (с опциональным флагом `keep_body` для сохранения ванильного поведения).",
        en: "Added full head & body rotation commands and expressions: `set pitch / yaw / body yaw / head yaw of <target> to <N>`, `set rotation of <target> to yaw <Y> pitch <P> [keep_body]` (including possessive `player's pitch/yaw/body yaw`), `align body of <target> [to <yaw>]`, `lock body of <target> [to <yaw>]` / `unlock body of <target>`, plus `body yaw of <target>` and `head yaw of <target>` expressions. Globally fixed vanilla body twist (`yBodyRot`) after teleporting to locations with `yaw`/`pitch` and at player animation start (with optional `keep_body` to opt out)."
      },
      "cfg-resource-priorities": {
        ru: "Добавлена система приоритетов очередности скачивания серверных ресурсов (`scriptcraft/.resource_priorities.json`, по умолчанию приоритет `0`): любой файл или папку в `resources/assets/` и `resources/fonts/` можно пометить приоритетом (`1..1000`, пресеты `100 / 50 / 10` или своё число) прямо из контекстного меню ПКМ в Проводнике Studio (с цветными бейджами `★100` / `▲50`). Приоритетные текстуры и шрифты передаются клиенту в самом начале очереди и мгновенно горячо регистрируются в `TextureManager` и `NanoVgEngine` по мере прихода — кастомные экраны загрузки больше не показывают черно-фиолетовый квадрат при первом входе!",
        en: "Added a server resource download priority system (`scriptcraft/.resource_priorities.json`, default priority `0`): mark any file or folder under `resources/assets/` or `resources/fonts/` with a priority (`1..1000`, presets `100 / 50 / 10`, or custom value) right from Studio Explorer's right-click context menu (displayed with `★100` / `▲50` badges). Priority textures and fonts stream first in the download queue and hot-register immediately into `TextureManager` and `NanoVgEngine` as they arrive — eliminating purple-black missing-texture squares on custom loading screens on first join!"
      },
      "studio-anim-editor": {
        ru: "Масштабное обновление 3D-редактора анимаций игрока в Studio: заменены все иконки на чёткие векторные `StudioIcons` (NanoVG); добавлены перенос/копирование кадров в другие конечности (меню `В кость ▾` с зеркалированием + умный `Ctrl+V` / `Ctrl+Shift+V`); раскрывающееся дерево костей и каналов (`Rot / Pos / Scale / Bend / Pivot`) прямо в таймлайне с вертикальным скроллбаром вместо переключателя «Кости/Каналы»; инструмент центра вращения `Pivot [P]` с пресетами (`Стопы / Пояс / Грудь / Сустав / Центр / Край`) и исправленным вращением `BODY`; тумблер `Авто-кадры` (Auto-Hold, ВКЛ по умолчанию) с визуальными полосами удержания; полностью починен перспективный вид от 1-го лица `1P`; добавлены Фантомные блоки (включая захват мира 3×3×3 вокруг игрока и синхронизированные с таймлайном анимации GeckoLib-блоков) и режим живого прозрачного фона мира с изолированным буфером глубины вьюпорта (фон никогда не «съедает» модельку и загруженное окружение при любом зуме/повороте); добавлена опциональная иерархия торса (`torsoParenting` — голова и руки двигаются вместе с торсом в редакторе и в игре); исправлено движение плаща (привязан к торсу через `CapeLayerMixin`) и добавлены тумблеры показа/скрытия плаща и привязанных 3D-пропов; добавлен тумблер **«Динам. хитбокс» (`dynamicHitbox`)**, динамически меняющий AABB-хитбокс, его смещение, поворот и высоту глаз игрока на сервере и клиенте в реальном времени по позе анимации (с зелёной 3D-рамкой превью в редакторе и мгновенным сбросом при `stop animation`, естественном завершении `endTick` или переходе на другую анимацию даже при активном `fade`).",
        en: "Major overhaul of Studio's 3D Player Animation Editor: replaced all icons with crisp vector `StudioIcons` (NanoVG); added copying keyframes to other limbs (`To bone ▾` dropdown with mirror toggle + smart `Ctrl+V` / `Ctrl+Shift+V`); collapsible bone-and-channel tree (`Rot / Pos / Scale / Bend / Pivot`) directly in the timeline with a vertical scrollbar replacing the old Bones/Channels toggle; Rotation Pivot tool `[P]` with quick presets (`Feet / Waist / Chest / Joint / Mid / End`) and fixed `BODY` rotation origin; `Auto-Hold` keyframe toggle (ON by default) with visual hold-span bars; fixed the blank 1st-Person (`1P`) perspective preview; added Phantom Blocks (with one-click 3×3×3 world capture and timeline-synced GeckoLib block animations) plus a live transparent World Backdrop mode with isolated viewport depth-buffer clearing (so the background never clips or eats the player model or captured blocks at any zoom/angle); added optional Torso Parenting (`torsoParenting` so head & arms follow torso rotation and position in both Editor and live gameplay); fixed cape animation attachment via `CapeLayerMixin` plus dedicated show/hide toggles for both cape and attached 3D props; added a **Dynamic Hitbox (`dynamicHitbox`)** toggle that updates the player's physical AABB, offset, world-facing rotation, and eye height on both server and client during playback (with a live green 3D wireframe preview in the editor and instant reset on `stop animation`, natural `endTick` completion, or animation switch even with `fade` enabled)."
      },
      "event-walk": {
        ru: "Добавлена полная поддержка обычной ходьбы (`walk` / `walking`) и общего движения (`moving`) по аналогии со `sprint` / `sprinting`: событие `on walk:` (плейсхолдеры `%walking%`, `%moving%`, поддержка `cancel event`), условия `<target|entity> is [not] walking|walk|moving`, выражения `walking of <target>`, `moving of <target>` и плейсхолдеры `%target_walking%` / `%target_moving%` в Look-HUD и `on look at`.",
        en: "Added full walking (`walk` / `walking`) and general movement (`moving`) detection matching `sprint` / `sprinting`: `on walk:` event (placeholders `%walking%`, `%moving%`, supports `cancel event`), conditions `<target|entity> is [not] walking|walk|moving`, expressions `walking of <target>` / `moving of <target>`, plus `%target_walking%` and `%target_moving%` in Look-HUD and `on look at`."
      },
      "eff-camera-cutscene": {
        ru: "Добавлена опциональная фиксация хитбокса игрока в любых катсценах (`play cutscene` и `move camera`): флаг `freeze_hitbox` (алиасы `fixed_hitbox`, `static_hitbox`, `lock_hitbox`, `immovable`, `freeze_body`; отключение — `free_hitbox`) жёстко удерживает физический хитбокс и тело игрока на месте на сервере и клиенте (без сноса гравитацией, водой, отдачей и толчками мобов/игроков) с автоматическим возвратом гравитации по завершении или `stop cutscene`.",
        en: "Added optional immovable player hitbox locking for all cutscenes (`play cutscene` and `move camera`): `freeze_hitbox` (aliases `fixed_hitbox`, `static_hitbox`, `lock_hitbox`, `immovable`, `freeze_body`; opt out with `free_hitbox`) anchors the player's physical hitbox and body in place on both server and client (preventing drift from gravity, water, knockback, or entity pushing) and restores gravity automatically on finish or `stop cutscene`."
      },
      "eff-teleport": {
        ru: "Телепортация в локацию с `yaw`/`pitch` и команды поворота взгляда теперь автоматически выравнивают тело (`yBodyRot`) по направлению взгляда (устранён ванильный перекрут торса, ломавший анимации игрока); добавлен опциональный флаг `keep_body` для сохранения ванильного поведения.",
        en: "Teleporting to a location with `yaw`/`pitch` and facing commands now automatically align the player's body (`yBodyRot`) to match look yaw (fixing vanilla torso twist that broke player animations); added optional `keep_body` flag to preserve vanilla behavior."
      },
      "screen-world-pip-camera": {
        ru: "Исправлено смещение высоты камеры (`+1.62` блока от `Camera.eyeHeight` игрока) у всех зеркал и CCTV-камер на 3D-экранах через `CameraPiPMixin` — теперь и зеркало, и камеры наблюдения рендерятся ровно из расчётной/указанной точки. Также добавлен синтаксис ручного задания расположения камеры зеркала прямо в строке: локальное смещение от зеркала `mirror offset|cam_offset <dx> <dy> <dz>` (вправо / вверх / вперёд из зеркала) или точная мировая точка `mirror at|camera at|from <X Y Z | {loc} | npc \"...\" | player \"...\" | self> [yaw <Y>] [pitch <P>] [looking at ...]` — работает в `create world screen`, внутри элементов `mirror \"<id>\"` и в `set mirror of world screen`.",
        en: "Fixed the `+1.62`-block vertical camera offset caused by player `Camera.eyeHeight` across all 3D screen mirrors and CCTV feeds via `CameraPiPMixin`, placing every mirror reflection and camera at its exact coordinates. Also added explicit mirror camera placement syntax right on the line: mirror-local offset `mirror offset|cam_offset <dx> <dy> <dz>` (right / up / forward out of the mirror) or explicit world location `mirror at|camera at|from <X Y Z | {loc} | npc \"...\" | player \"...\" | self> [yaw <Y>] [pitch <P>] [looking at ...]` across `create world screen`, `mirror \"<id>\"` elements, and `set mirror of world screen`."
      },
      "struct-define-keybind": {
        ru: "Добавлена система пользовательских элементов управления в ванильных «Настройки → Управление → Назначение клавиш» (`define keybind \"<id>\":` с `name`, `category`, `default` для клавиш и кнопок мыши, `in_gui`, сохранением переназначений и живым `/sc reload` без перезапуска, событиями `on keybind [release|hold] \"<id>\":` и условием `player is pressing keybind \"<id>\"`), а также **живое чтение ЛЮБОЙ привязки клавиши или мыши клиента (ванильной, любого мода или кастомной) по ID в реальном времени**: 0-мс клиентские плейсхолдеры `%keybind:<id>%`, `%keybind_short:<id>%`, `%keybind_code:<id>%`, `%key:<id>%` в HUD, GUI, 3D-экранах и вейпоинтах (обновляются мгновенно при смене в «Управлении»!) + серверные выражения `keybind \"<id>\" of player`, `short keybind \"<id>\" of player`, `keybind code \"<id>\" of player` и `all keybinds of player`.",
        en: "Added custom keybinds directly inside Minecraft's vanilla Options → Controls → Key Binds (`define keybind \"<id>\":` with `name`, `category`, keyboard/mouse `default`, `in_gui`, persistent rebinds, hot `/sc reload` without restart, `on keybind [release|hold] \"<id>\":` events, and `player is pressing keybind \"<id>\"` condition), plus **real-time querying of ANY client key or mouse binding (vanilla, any installed mod, or custom) by ID**: zero-latency client placeholders `%keybind:<id>%`, `%keybind_short:<id>%`, `%keybind_code:<id>%`, `%key:<id>%` across HUD, GUI, 3D screens, and waypoints (updating instantly when rebound in Controls!) alongside server expressions `keybind \"<id>\" of player`, `short keybind \"<id>\" of player`, `keybind code \"<id>\" of player`, and `all keybinds of player`."
      },
      "expr-property": {
        ru: "Добавлена полная арифметика и сброс ко ВСЕМ изменяемым числовым свойствам игроков и сущностей: `add <N> to <свойство> of <цель>`, `remove|subtract <N> from <свойство> of <цель>`, `increase|decrease|multiply|divide <свойство> of <цель> by <N>`, `set <свойство> of <цель> to <N>` и `reset <свойство> of <цель>` (включая притяжательные формы `player's max health` и работу на мобах!). Поддерживаются `health`, `max health`, `food`/`hunger`, `saturation`, `level`/`xp level`, `xp`/`experience`, `air`/`oxygen`, `absorption`, `walk speed`, `fly speed`, `fire ticks`, `fall distance`, `x`, `y`, `z`, `yaw`, `pitch`, `body yaw`, `head yaw`, `scale`, `visual scale`, `reach`, `step height`, `gravity`, `armor`, `attack damage`, `selected slot` и `hotbar slot`.",
        en: "Added full arithmetic and reset actions across ALL mutable numeric player and entity properties: `add <N> to <property> of <target>`, `remove|subtract <N> from <property> of <target>`, `increase|decrease|multiply|divide <property> of <target> by <N>`, `set <property> of <target> to <N>`, and `reset <property> of <target>` (including possessive `player's max health` and living entities/mobs!). Covers `health`, `max health`, `food`/`hunger`, `saturation`, `level`/`xp level`, `xp`/`experience`, `air`/`oxygen`, `absorption`, `walk speed`, `fly speed`, `fire ticks`, `fall distance`, `x`, `y`, `z`, `yaw`, `pitch`, `body yaw`, `head yaw`, `scale`, `visual scale`, `reach`, `step height`, `gravity`, `armor`, `attack damage`, `selected slot`, and `hotbar slot`."
      }
    },
    "1.5.7": {
      "event-geo-anim": {
        ru: "Добавлены тиковые события процесса анимаций (`on geo entity|mob|block|item|prop animation tick|playing`) с плейсхолдерами прогресса `%tick%`, `%elapsed%`, `%remaining%`, `%progress%`, `%percent%`, а также полный жизненный цикл (`start` / `tick` / `finish`), условия и выражения для 3D-пропов (`attach prop ... animation`).",
        en: "Added per-tick animation progress events (`on geo entity|mob|block|item|prop animation tick|playing`) exposing `%tick%`, `%elapsed%`, `%remaining%`, `%progress%`, and `%percent%`, plus full `start` / `tick` / `finish` events, conditions, and expressions for attached 3D props (`attach prop ... animation`)."
      },
      "event-player-anim": {
        ru: "Добавлено тиковое событие проигрывания анимации игрока `on player animation tick|playing|progress [of \"<id>\"]` с плейсхолдерами `%tick%`, `%elapsed%`, `%remaining%`, `%progress%`, `%percent%` (нулевая нагрузка при отсутствии подписчиков).",
        en: "Added per-tick player animation progress event `on player animation tick|playing|progress [of \"<id>\"]` exposing `%tick%`, `%elapsed%`, `%remaining%`, `%progress%`, and `%percent%` (zero overhead when no scripts listen)."
      },
      "eff-camera-cutscene": {
        ru: "Добавлены закреплённая 3rd-person / орбитальная камера от игрока (`play cutscene ... third_person|follow|orbit [distance D] [height H] [shoulder S] [yaw Y] [pitch P] [world_yaw|relative_yaw] [no_clip|collide]`), плавный скриптовый поворот камеры в любой момент (`rotate camera [of <target>] to|by yaw/pitch/look at ... [in <N>s]`, `set camera orbit ...`) и блокировка переключения перспективы F5 (`lock_f5` / `allow_f5` в катсценах и автономные команды `set|lock|unlock|reset perspective`).",
        en: "Added pinned third-person / follow / orbit player cameras (`play cutscene ... third_person|follow|orbit [distance D] [height H] [shoulder S] [yaw Y] [pitch P] [world_yaw|relative_yaw] [no_clip|collide]`), smooth on-demand scripted camera rotation (`rotate camera [of <target>] to|by yaw/pitch/look at ... [in <N>s]`, `set camera orbit ...`), and F5 perspective locking (`lock_f5` / `allow_f5` in cutscenes plus standalone `set|lock|unlock|reset perspective`)."
      },
      "screen-world-pip-camera": {
        ru: "Исправлена камера и оптика плоского зеркала на 3D-экранах (mirror): виртуальный отражённый глаз теперь размещается строго за плоскостью зеркала (C = E - 2·d·N) и проецируется через несимметричную пирамиду отсечения (Off-Axis Perspective Frustum) точно по 4 физическим углам зеркала (включая наклонные, двусторонние и вложенные зеркала) с автоматическим отсечением стены позади зеркала ближней плоскостью, 1:1 масштабом без искажений при любых пропорциях и поддержкой вида от третьего лица (F5). Проведена глубокая оптимизация FPS для 3D-экранов с зеркалами и CCTV-камерами: LevelRendererPiPMixin полностью обходит фоновую пересборку графа чанков (setupRender / RenderChunkStorage) и компиляцию чанков во время PiP на ванильном Forge, отбирая видимые секции локально из ViewArea в радиусе 56–80 блоков с сортировкой Early-Z; отключены лишние raycast (pick), объёмные облака и тяжёлые оверлеи внутри FBO, внедрены бюджет не более 1 захвата/кадр, адаптивная защита от просадок FPS, автоснижение частоты по дистанции и при неподвижном наблюдателе, а также батч-отрисовка CRT/NV-сканлайнов в 1 draw call.",
        en: "Fixed 3D World Screen planar mirror camera optics (mirror): the virtual reflected eye is now placed accurately behind the mirror plane (C = E - 2·d·N) using an exact Off-Axis Perspective Frustum fitted to the mirror's 4 physical corners (including tilted, double-sided, and sub-panel mirrors) with automatic near-plane clipping of backing walls, distortion-free 1:1 aspect ratio at any screen size, and proper F5 third-person camera support. Delivered a major FPS optimization for 3D screens with mirrors and CCTV cameras: LevelRendererPiPMixin bypasses background chunk visibility-graph rebuilds (setupRender / RenderChunkStorage) and chunk compilation during PiP on vanilla Forge by selecting compiled sections directly from ViewArea within a clamped 56–80 block radius sorted front-to-back for Early-Z; skipped redundant pick raycasts, clouds, and nested world overlays during FBO capture; enforced max 1 capture/frame with an adaptive frame-time cooldown, distance and stationary-viewer FPS throttling, and single-draw-call batched CRT/NV scanlines."
      }
    },
    "1.5.6": {
      "screen-world-pip-camera": {
        ru: "Добавлены живые мониторы, CCTV-камеры наблюдения и плоские зеркала прямо на 3D-экранах в мире (Render-to-Texture / Picture-in-Picture через внеэкранный FBO): однострочные и с оверлеем create world screen ... camera at <X Y Z|лок|npc|player> / mirror, отдельные элементы camera \"<id>\" и mirror \"<id>\" внутри 3D-экранов для мультиэкранных постов охраны (доступны также прямо в палитре Элементов Редактора GUI/3D-экранов Studio с кнопкой «📍» подстановки ваших координат и выбором видеофильтра!), переключение каналов на лету через set camera / set mirror of world screen, слежение за живыми NPC и игроками (looking at npc \"...\"), видеофильтры (crt, nightvision, thermal, gray, none), настройка fov/fps/res и встроенный планировщик (максимум 2 FBO/кадр, отсечка за спиной и по дистанции, защита от рекурсии и автоочистка VRAM).",
        en: "Added live monitors, CCTV security cameras, and planar mirrors directly on in-world 3D screens (offscreen FBO Render-to-Texture / Picture-in-Picture): whole-screen create world screen ... camera at <X Y Z|loc|npc|player> / mirror (standalone or with UI overlay), individual camera \"<id>\" and mirror \"<id>\" elements for multi-feed security desks on a single 3D screen (also integrated into Studio's GUI/3D Screen Elements dock with a one-click \"📍\" current-position picker and filter chips!), live channel switching with set camera / set mirror of world screen, real-time NPC/player tracking (looking at npc \"...\"), video filters (crt, nightvision, thermal, gray, none), configurable fov/fps/res, and a built-in scheduler (max 2 FBO renders/frame, frustum & distance culling, recursion guard, and automatic VRAM cleanup)."
      },
      "struct-define-block": {
        ru: "Добавлено свойство block_light: true|false|0..15 (синонимы light_block, blocks_light, block_skylight, opaque_light) в define block и Редактор блоков Studio: позволяет полностью блокировать дневной/небесный и блочный свет даже у неполных 3D-моделей и блоков с уникальным хитбоксом БЕЗ X-ray просвечивания соседних блоков (также full: true теперь всегда блокирует дневной свет). Проведена глубокая оптимизация рендера и массового ломания кастомных блоков: статичные блоки больше не создают ScriptBlockEntity, не попадают в глобальный список BlockEntityRenderer, кэшируют геометрию/окклюзию/свет в O(1), имеют быстрый путь в DynamicBakedModel (ModelData.EMPTY) и обновляют многоблочные коллайдеры без каскадных обновлений соседей.",
        en: "Added block_light: true|false|0..15 (aliases light_block, blocks_light, block_skylight, opaque_light) to define block and Studio Block Editor: blocks daylight/skylight and blocklight even on non-full 3D models and custom hitboxes WITHOUT X-ray face culling on adjacent blocks (full: true also reliably blocks skylight). Delivered major custom-block rendering and mass-breaking optimizations: static custom blocks no longer allocate ScriptBlockEntity or register in the global BlockEntityRenderer list, cache occlusion/light/shape metadata in O(1), short-circuit DynamicBakedModel via ModelData.EMPTY, and remove multi-block colliders without cascading neighbor update storms."
      },
      "struct-define-particle": {
        ru: "Полностью переработана система VFX-частиц (define particle, play/spawn/attach/stop vfx и FX Studio): добавлены режимы воспроизведения как у анимаций (once / loop / burst), длительность (duration / for <время>), смещение точки спавна (offset x y z), локальное пространство по взгляду (local_space), направленный полёт частиц к цели или живой сущности (to <X Y Z | лок | цель>), новые формы line и orbit, именованные инстансы (id \"<имя>\" + stop vfx \"<имя>\"), исправлены баги спавна кастомных VFX через spawn particle (включая переменные-локации {loc}, radius, градиент цветов и кавычки), исправлена потокобезопасность ParticlePacket и гравитация 1:1 с FX Studio, а в FX Studio добавлены кнопки 1× / ∞ / Залп и живой тест «▶ В мире» прямо перед глазами без /sc reload.",
        en: "Overhauled the VFX particle system (define particle, play/spawn/attach/stop vfx, and FX Studio): added animation-style playback modes (once / loop / burst), duration (duration / for <time>), spawn offset (offset x y z), entity yaw local_space, directed particle flight toward coordinates or live moving entities (to <X Y Z | loc | target>), new line and orbit shapes, named instances (id \"<name>\" + stop vfx \"<name>\"), fixed custom VFX spawning via spawn particle (including {loc} variables, radius, color overrides, and quoted IDs), moved ParticlePacket handling onto the main client thread with 1:1 gravity matching FX Studio, and added 1× / ∞ / Burst preview modes plus a live \"▶ World\" test button inside FX Studio."
      },
      "struct-dynamic-blocks": {
        ru: "Добавлена поддержка погранного текстурирования, разделения любой грани на 2 половины и защиты от перезаписи для всех динамических блоков-хамелеонов (кубов, полублоков, ступенек, вертикальных плит, панелей, клиньев и кастомных JSON-моделей): обычный ПКМ с блоком автоматически наносит текстуру на все незакрашенные грани и пустые половины, Ctrl + ПКМ — на конкретную грань целиком, Alt + ПКМ — делит грань по горизонтали (верх/низ или север/юг) с живой визуальной рамкой подсветки и красит наведённую половину, Alt + Ctrl + ПКМ — делит грань по вертикали (лево/право), включая точный разрез 3D-квадов кастомных JSON-моделей; по умолчанию включена защита от переодевания (dynamic_replace: false), добавлены свойства dynamic_faces / dynamic_split / dynamic_replace в define block и Редактор блоков Studio, сброс грани/половины через Shift + Ctrl/Alt + ПКМ пустой рукой, сохранение граней и половин в Pick Block (СКМ), смешанный рендер solid/cutout/translucent и скриптовый синтаксис set/reset camouflage|texture ... face <dir> [bottom|top|left|right].",
        en: "Added per-face texturing, 2-half face splitting, and overwrite protection across all dynamic chameleon blocks (cubes, slabs, stairs, vertical slabs, panes, slopes, and custom JSON models): plain RMB with a block auto-textures untextured faces and remaining empty halves, Ctrl + RMB textures the clicked face whole, Alt + RMB splits the face horizontally (bottom/top or north/south) with a live wireframe preview highlight and paints the aimed half, and Alt + Ctrl + RMB splits vertically (left/right) with exact Sutherland-Hodgman quad clipping even on custom 3D JSON models; overwrite protection is enabled by default (dynamic_replace: false), with dynamic_faces / dynamic_split / dynamic_replace toggles in define block and Studio Block Editor, single-face/single-half clear via Shift + Ctrl/Alt + RMB with an empty hand, Pick Block NBT preservation, mixed per-face solid/cutout/translucent rendering, and per-half script commands set/reset camouflage|texture ... face <dir> [bottom|top|left|right]."
      },
      "hud-dynamic": {
        ru: "Устранены мерцание и подлагивания HUD при ломании блоков: обновление существующей группы через create hud теперь выполняется дифф-патчем на месте без RemoveGroup (ноль мигания и сброса анимаций), в ClientHud кэшируются адаптивный масштаб и флаги слоёв, отключены лишние per-element flush и очистка буфера глубины для чистых 2D-элементов, в ClientLookTracker убрано 280-мс мигание инфокарточки при смене сломанных блоков, а ClientColoredLights больше не сканирует чанки и предметы в мире, когда нет блоков/предметов с light_color.",
        en: "Eliminated HUD flickering and frame stutter while breaking blocks: updating an existing group via create hud now diffs in place instead of emitting RemoveGroup (zero blink or animation resets), ClientHud caches responsive scale and layer flags while eliminating per-element GPU flushes and unnecessary depth-buffer clears for pure 2D elements, ClientLookTracker keeps Look-HUD cards visible smoothly when transitioning between broken blocks, and ClientColoredLights skips chunk and item-entity scans completely when no colored light blocks, items, or script lights are active."
      }
    },
    "1.5.5": {
      "event-look-at": {
        ru: "Исправлены выражения с целью target (suffix of target, prefix of target, group of target, meta ... of target, health/armor/food/gamemode/ping/tool/world of target, target's ..., attribute \"...\" of target) в событиях on look at и Look-HUD: TargetParser и ExprParser теперь распознают target / target-player / target-entity / looked-player / looked-entity, контекстный LuckPerms PlayerAdapter корректно читает suffix, prefix, meta и группы онлайн-игроков с запасным перебором карт суффиксов/префиксов, а в on look at добавлен расширенный набор плейсхолдеров цели (%target_prefix%, %target_suffix%, %target_group%, %target_groups%, %target_display_name%, %target_gamemode%, %target_ping%, %target_food%, %target_armor%, %target_level%, %target_xp%, %target_tool%, %target_offhand%, %target_helmet%, %target_chestplate%, %target_leggings%, %target_boots%, %target_world%, %target_biome%, %target_sneaking%, %target_sprinting%, %target_flying%).",
        en: "Fixed target expressions (suffix of target, prefix of target, group of target, meta ... of target, health/armor/food/gamemode/ping/tool/world of target, target's ..., attribute \"...\" of target) in on look at and Look-HUD: TargetParser and ExprParser now resolve target / target-player / target-entity / looked-player / looked-entity, contextual LuckPerms PlayerAdapter accurately reads online suffix, prefix, meta, and groups with map fallbacks, and on look at exposes expanded target placeholders (%target_prefix%, %target_suffix%, %target_group%, %target_groups%, %target_display_name%, %target_gamemode%, %target_ping%, %target_food%, %target_armor%, %target_level%, %target_xp%, %target_tool%, %target_offhand%, %target_helmet%, %target_chestplate%, %target_leggings%, %target_boots%, %target_world%, %target_biome%, %target_sneaking%, %target_sprinting%, %target_flying%)."
      },
      "hud-look-inspect": {
        ru: "Обновлён клиентский Look-HUD: выражения suffix of target, prefix of target, group of target, health of target, target's ..., кастомные bar с attribute \"...\" of target и расширенные плейсхолдеры %target_prefix%, %target_suffix%, %target_group%, %target_ping%, %target_gamemode%, %target_tool% и др. корректно вычисляются в реальном времени. Сканирование прицела ускорено до 20 Гц с антидребезгом 160 мс (ноль моргания), трава/цветы/ковры больше не перекрывают наведение на игрока, обработка LookSyncPacket переведена в главный поток клиента, а для Look-HUD с серверными переменными полностью устранено мелькание сырых %{var}%/{var} и данных предыдущей цели.",
        en: "Upgraded client-driven Look-HUD: suffix of target, prefix of target, group of target, health of target, target's ..., custom bar bindings with attribute \"...\" of target, and expanded placeholders %target_prefix%, %target_suffix%, %target_group%, %target_ping%, %target_gamemode%, %target_tool%, etc. now evaluate cleanly in real time. Aim scanning runs at 20 Hz with 160ms anti-jitter hysteresis (zero flicker), non-solid blocks (grass/flowers/carpets) no longer occlude aiming at players, LookSyncPacket runs strictly on the main client thread, and server-bound Look-HUD cards never flash raw %{var}%/{var} tokens or stale data from a previous target."
      },
      "eff-moving-structures": {
        ru: "Полностью переработаны физика, коллизия, скорость и финализация «Плавных движущихся конструкций» (лифты и двери): добавлена по-блочная твёрдая коллизия VoxelShape через Mixin, swept-захват пола и безопасный перенос без проваливания под лифт и без застревания в стенах шахты для локального игрока, других игроков и всех сущностей, исправлены склеенные длительности (2s, 3.5s, 40t) и ~-координаты относительно самой конструкции, добавлены относительное смещение by <dx dy dz>, постоянная скорость speed <бл/с>, бесшовная установка блоков and place (с сохранением NBT и пересчётом ParentPos у geo_collider), а также авто-возврат блоков при остановке сервера и очистка клиентского кэша при входе (ноль зависших/неубираемых блоков после перезапуска).",
        en: "Overhauled Moving Structures (elevators & doors) collision, riding physics, speed, and block placement: added exact per-cell solid VoxelShape collision via Mixin, swept floor capture, and world-collision-safe carrying with zero fall-through or shaft-wall wedging for local players, remote players, and all entities, fixed glued durations (2s, 3.5s, 40t) and ~ coordinates relative to the structure anchor, added relative by <dx dy dz>, constant speed <blocks/sec>, instant flicker-free and place auto-solidification (preserving BlockEntity NBT and remapping geo_collider ParentPos), plus automatic block restoration on server shutdown and client cache clear on login (zero stuck/unbreakable ghost blocks after server restarts)."
      },
      "eff-camera-cutscene": {
        ru: "Добавлена полноценная поддержка удалённых CCTV-камер в дальних/непрогруженных чанках и опциональная блокировка клавиатуры в play cutscene / move camera: сервер автоматически прогружает и стримит чанки (CCTV_TICKET + ChunkMap/TrackedEntity/PlayerList Mixin), клиент сам обновляет центр чанков и пересобирает ViewArea по мере прихода дальних чанков без ручного F3 + A, доставляя в реальном времени блоки, всех мобов/игроков/NPC и 3D-звуки (включая кастомные .ogg), с мгновенным возвратом чанков по stop cutscene. Добавлены форма at <лок|X Y Z> [yaw Y] [pitch P], передача переменных-локаций в points {cam}, флаги cctv / load_chunks / no_load_chunks, view_distance <2..8>, infinite, свободное вращение камеры мышкой (free_look) и контроль клавиатуры: free_keys (по умолчанию — клавиатура свободна), lock_keys (блокирует ванильные клавиши, оставляя on key скрипта для переключения камер), lock_all_keys (блокирует всё, кроме ESC) и allow_interact.",
        en: "Added full remote CCTV camera support in distant/unloaded chunks plus optional keyboard lock/unlock controls for play cutscene and move camera: the server automatically loads and streams chunks around the remote camera (CCTV_TICKET + ChunkMap/TrackedEntity/PlayerList mixins) while the client automatically updates its chunk cache center and rebuilds rendered sections as remote chunks arrive (no manual F3 + A needed), delivering live blocks, mobs/players/NPCs, and 3D audio (including custom .ogg sounds) and cleanly restoring chunks on stop cutscene. Added at <loc|X Y Z> [yaw Y] [pitch P], direct location variables in points {cam}, cctv / load_chunks / no_load_chunks, view_distance <2..8>, infinite, mouse pan/tilt (free_look), and keyboard controls: free_keys (default — keyboard enabled), lock_keys (blocks vanilla keys while keeping script on key active for switching cameras), lock_all_keys (blocks all keys except ESC), and allow_interact."
      },
      "eff-prop-attach": {
        ru: "Расширены настройки 3D Prop Gizmo редактора и рантайма attach prop: добавлены отдельный выбор пути к файлу анимаций anim_file \"<ns:animations/...animation.json>\" (с Tab-автодополнением и автоподстановкой первого клипа), выбор имени клипа animation \"<clip>\" прямо из выбранного файла, скорость воспроизведения anim_speed <0..10>, режим anim_mode auto|loop|once|hold, полное свечение glow (fullbright), отдельная маска свечения glow_texture \"<ns:path.png>\", цветовой оттенок color #AARRGGBB (с цветовым пикером в Studio), а также кнопки ▶/⏸ и ↺ для управления анимацией прямо в 3D-превью Gizmo.",
        en: "Expanded the 3D Prop Gizmo editor and attach prop runtime: added an explicit animation file path anim_file \"<ns:animations/...animation.json>\" (with Tab resource autocomplete and auto-fill of the first clip), live clip-name autocomplete in animation \"<clip>\" from the chosen file, playback speed anim_speed <0..10>, play mode anim_mode auto|loop|once|hold, fullbright glow toggle, custom glow_texture \"<ns:path.png>\", ARGB color tint (with Studio color picker), and ▶/⏸ pause & ↺ restart buttons right inside the 3D Gizmo preview."
      }
    },
    "1.5.4": {
      "screen-anim-chains": {
        ru: "Добавлены 100% клиентские цепочки UI-анимаций без серверных wait и лишних пакетов для GUI, HUD, 3D-экранов и ванильных оверлеев: anim_after \"<element_id>[:enter|text|exit]\" (запуск элемента после завершения появления, печатания текста или вылета другого элемента), отрицательный anim_delay (нахлёст, например -120 мс), клиентское автоскрытие stay <мс|2.5s> с автоматическим exit_anim и каскад группы stagger <мс>, плюс выбор цепочки и кнопка «▶ Цепь» прямо в Studio GUI/HUD Editor.",
        en: "Added 100% client-side UI animation chains with zero server wait timers or extra packets across GUI, HUD, 3D World Screens, and Vanilla Overlays: anim_after \"<element_id>[:enter|text|exit]\" (triggers after another element's enter, text reveal, or exit phase finishes), negative overlap anim_delay (e.g. -120 ms), client-side auto-hide stay <ms|2.5s> with automatic exit_anim, and group cascade stagger <ms>, plus chain selector and \"▶ Chain\" replay button in Studio GUI/HUD Editor."
      },
      "screen-ui-animations": {
        ru: "Добавлено более 70 новых вариаций UI-анимаций во ВСЕ категории (GUI, HUD, 3D-экраны, списки и ванильные оверлеи): hover_anim (+12: magnetic, float_up, swing, glitch_hover, prism, skew_x, elastic_scale, elevate, ripple, corner_brackets, aura, double_border), enter_anim (+14: elastic_pop, slide_fade_*, curtain_left/right, unfold_x/y, spiral_in, squash_in, skew_in, slam_in, pixel_snap), exit_anim (+12: slide_fade_*, glitch_out, flip_out, elastic_out, spiral_out, squash_out, drop_out, curtain_out, evaporate), idle_anim (+12: orbit, wave_y, glow_pulse, rainbow_border, radar_sweep, pendulum, levitate, glitch_idle, sparkle, flicker_neon, heartbeat_glow, marquee_border), list_anim (+10: elastic_glide, neon_rail, slide_left_reveal, flip_in, depth_lift, aurora_hover, ripple_row, bracket_focus, type_reveal, magnetic_row), text_anim (+10: slide_chars, bounce_chars, shimmer_text, neon_pulse, matrix, scramble_in, color_wave, rgb_glow, shake_text, pulse_chars) и anim_ease (+6: ease_in, ease_in_out, elastic, back_out, expo_out, cubic_out).",
        en: "Added 70+ new UI animation variations across ALL categories (GUI, HUD, 3D World Screens, lists, and vanilla overlays): hover_anim (+12: magnetic, float_up, swing, glitch_hover, prism, skew_x, elastic_scale, elevate, ripple, corner_brackets, aura, double_border), enter_anim (+14: elastic_pop, slide_fade_*, curtain_left/right, unfold_x/y, spiral_in, squash_in, skew_in, slam_in, pixel_snap), exit_anim (+12: slide_fade_*, glitch_out, flip_out, elastic_out, spiral_out, squash_out, drop_out, curtain_out, evaporate), idle_anim (+12: orbit, wave_y, glow_pulse, rainbow_border, radar_sweep, pendulum, levitate, glitch_idle, sparkle, flicker_neon, heartbeat_glow, marquee_border), list_anim (+10: elastic_glide, neon_rail, slide_left_reveal, flip_in, depth_lift, aurora_hover, ripple_row, bracket_focus, type_reveal, magnetic_row), text_anim (+10: slide_chars, bounce_chars, shimmer_text, neon_pulse, matrix, scramble_in, color_wave, rgb_glow, shake_text, pulse_chars), and anim_ease (+6: ease_in, ease_in_out, elastic, back_out, expo_out, cubic_out)."
      },
      "hud-look-inspect": {
        ru: "Добавлены клиентские Look-HUD инфокарточки прямо внутри create hud (create hud \"<group>\" [for <target>] on_look <block|player|entity|npc|location|any> [\"<filter>\"|<X Y Z>] [range <R>] [radius <r>] [above_target [offset <Y>]]:): 0 мс показ с клиентскими плейсхолдерами (%target_name%, %target_hp%, %target_distance%, %parent_block% и др.) + автоматическая подгрузка живых серверных переменных и выражений ({role::%target%}, %prefix%, атрибуты) только при наведении, 3D-проекция над целью (above_target), поддержка geo_collider ParentBlock и кнопка «+Карт» в Studio HUD Editor.",
        en: "Added client-driven Look-HUD inspect cards directly inside create hud (create hud \"<group>\" [for <target>] on_look <block|player|entity|npc|location|any> [\"<filter>\"|<X Y Z>] [range <R>] [radius <r>] [above_target [offset <Y>]]:): 0ms client appearance with instant placeholders (%target_name%, %target_hp%, %target_distance%, %parent_block%, etc.) plus live server variable and expression evaluation ({role::%target%}, %prefix%, attributes) only while aiming, optional 3D world-to-screen floating mode (above_target), geo_collider ParentBlock resolution, and one-click \"+Card\" preset in Studio HUD Editor."
      },
      "event-look-at": {
        ru: "Добавлены умные события взгляда без лагов on look at и on look away для блоков (с geo_collider ParentBlock), игроков, сущностей/мобов, NPC и мировых точек (location X Y Z radius r): клиент сам делает лёгкий 10 Гц raycast и отправляет пакет на сервер ТОЛЬКО в момент смены цели (0 пакетов, пока игрок смотрит на один объект). Доступны event-block, event-entity, event-location, полные плейсхолдеры (%target%, %target_name%, %target_kind%, %target_id%, %parent_block%, %target_hp%, %distance%, %old_target%...), условие <player> is [not] looking at ... и выражения looked block|parent_block|entity|player|npc|location|distance|name|kind|id|facing|hp|max_hp [of <player>].",
        en: "Added zero-lag smart look events on look at and on look away for blocks (with geo_collider ParentBlock support), players, entities/mobs, NPCs, and world hotspots (location X Y Z radius r): the client runs a lightweight 10 Hz raycast and sends a tiny packet ONLY when the looked-at target changes (0 packets while staring at the same target). Provides event-block, event-entity, event-location, full placeholders (%target%, %target_name%, %target_kind%, %target_id%, %parent_block%, %target_hp%, %distance%, %old_target%...), condition <player> is [not] looking at ..., and expressions looked block|parent_block|entity|player|npc|location|distance|name|kind|id|facing|hp|max_hp [of <player>]."
      }
    },
    "1.5.3": {
      "cfg-resourceCacheMode": {
        ru: "Добавлена индивидуальная серверная защита клиентского кэша ресурсов resourceCacheMode в scriptcraft/config.toml (по умолчанию \"encrypted\"): файлы хранятся в зашифрованном хранилище AES-256-GCM с обезличенными HMAC-SHA256 именами (.scv) и шифрованным индексом (.idx.scv); 256-битный ключ лежит только на сервере (scriptcraft/.vault.key), передаётся клиенту в RAM на время сессии и очищается при выходе; расшифровка происходит на лету в памяти без распаковки на диск; старые открытые файлы кэша автоматически шифруются на месте без повторного скачивания, а открытые копии удаляются. Также доступны режимы \"memory\" (строго только в RAM без записи на диск) и \"plain\" (обычный открытый кэш).",
        en: "Added per-server client resource cache protection via resourceCacheMode in scriptcraft/config.toml (default \"encrypted\"): synced assets are stored in an AES-256-GCM encrypted vault with HMAC-SHA256 obfuscated filenames (.scv) and an encrypted index (.idx.scv); the 256-bit key stays server-side in scriptcraft/.vault.key, is delivered to client RAM only for the active session, and is wiped on disconnect; assets decrypt on the fly in memory without ever unpacking plaintext to disk; previously cached plain files are automatically migrated and encrypted locally with zero re-download and their plain copies removed. Also supports \"memory\" (strict RAM-only, nothing written to disk) and \"plain\" (open folder cache)."
      },
      "expr-geo-collider-parent": {
        ru: "Исправлен краш клиента при пересборке чанков (ModelBlockRenderer.tesselateBlock / Ambient Occlusion) рядом с невидимыми ячейками автохитбокса scriptcraft:geo_collider: коллайдер больше не вызывает getShape/getCollisionShape при расчёте AO/окклюзии соседних блоков, защищён от выхода ParentPos за границы RenderChunkRegion (например на стыке чанков или после WorldEdit/клонирования), а вставка схематик (paste schematic) автоматически пересчитывает ParentPos и ParentFacing относительно новой позиции и поворота.",
        en: "Fixed a client chunk-rebuilding crash (ModelBlockRenderer.tesselateBlock / Ambient Occlusion) near invisible scriptcraft:geo_collider auto-hitbox cells: colliders no longer invoke getShape/getCollisionShape during neighbor AO/occlusion queries, safely guard against ParentPos coordinates outside RenderChunkRegion bounds (such as across chunk borders or after WorldEdit/clone), and paste schematic now automatically remaps ParentPos and ParentFacing for the pasted location and rotation."
      },
      "eff-spotlight": {
        ru: "Добавлены динамические направленные прожекторы, фонарики и фары (spawn/attach spotlight): настоящий конус света с 3D-окклюзией стен, объёмным 3D-лучом (beam), вращением (spin), мерцанием (flicker), привязкой к взгляду игрока, руке или корпусу транспорта и подсветкой 3D-сущностей/Geo-моделей — работает на ванильном Forge без шейдеров и Embeddium.",
        en: "Added dynamic directional spotlights, flashlights, and vehicle headlights (spawn/attach spotlight): real-time raycasted light cones with 3D wall occlusion, volumetric 3D beam, spin, flicker, player look/hand or entity/vehicle body attachment, and 3D entity/Geo illumination — works on vanilla Forge without shaders or Embeddium."
      },
      "eff-decal": {
        ru: "Добавлены мировые декали / наклейки на поверхности блоков (place decal): плоские прозрачные PNG-текстуры на любой грани блока без замены блоков и спавна сущностей, совместимые с зашифрованным кэшем ClientResourceVault, с поворотом, размером WxH, тинтом, прозрачностью, свечением (emissive), плавным исчезновением (ttl/duration), сохранением (persistent) и очисткой в радиусе.",
        en: "Added world surface decals (place decal): flat transparent PNG textures placed on any block face without replacing blocks or spawning entities, fully compatible with the encrypted ClientResourceVault cache, supporting rotation, WxH size, tint, alpha, emissive glow, smooth TTL fade-out, persistence (decals.json), and radius cleanup."
      },
      "struct-define-ai-patrol": {
        ru: "Добавлена полноценная система ИИ и патрулирования (define patrol и define ai) сразу для NPC (spawn npc) и мобов (define entity / ванильные мобы): конечный автомат состояний (idle, patrol, investigate, chase, attack, flee, return), конус зрения FOV с проверкой стен, слух (notify ai sound), автоматическое открывание дверей и калиток, анимации состояний, плюс визуальные редакторы Патрулей (с 3D-камерой расстановки точек!) и Профилей ИИ (с радаром зрения и слуха) в Studio.",
        en: "Added a full AI and patrol system (define patrol and define ai) for both NPCs (spawn npc) and mobs (define entity / vanilla mobs): finite state machine (idle, patrol, investigate, chase, attack, flee, return), FOV vision cone with wall line-of-sight checks, hearing/noise alerts (notify ai sound), automatic door and fence-gate opening, state animations, plus visual Patrol (with 3D Free-Cam waypoint picker) and AI Profile (with vision/hearing radar) editors in Studio."
      },
      "event-ai-patrol": {
        ru: "Добавлены события ИИ и патрулирования для NPC и мобов: on ai/npc/mob spot target, lose target, reach waypoint, state change и hear sound.",
        en: "Added AI and patrol events for both NPCs and mobs: on ai/npc/mob spot target, lose target, reach waypoint, state change, and hear sound."
      },
      "screen-vanilla-overlay": {
        ru: "Добавлены интерактивные оверлеи поверх живых ванильных меню (overlay screen / attach screen on vanilla <menu>:), события on open и on close для всех ванильных экранов (инвентарь, креатив, ESC, настройки, управление, графика, звук, язык, ресурспаки, сундук, верстак, печь, наковальня, чародейство, торговец, чат, TAB и др.), выражение vanilla menu of player, а также 1:1 живой предпросмотр ванильных меню и переключатель Замена/Оверлей в GUI-редакторе Studio.",
        en: "Added interactive overlays directly on top of live vanilla screens (overlay screen / attach screen on vanilla <menu>:), full on open and on close events across all vanilla menus (inventory, creative, pause/ESC, options, controls, video, sound, language, resource packs, chest, crafting, furnace, anvil, enchanting, villager, chat, TAB, etc.), vanilla menu of player expression, and 1:1 live vanilla menu previews with Replace/Overlay mode toggle in Studio GUI Editor."
      },
      "screen-list-row-boxes": {
        ru: "Исправлен баг позиционирования и масштабирования суб-виджетов (RowWidget) в строках списка: предпросмотр в конструкторе строки теперь рендерится в реальных пропорциях строки списка с точными координатами перетаскивания, а 3D-виджеты player/entity и item корректно центрируются и масштабируются без срыва обрезки списка.",
        en: "Fixed a positioning and scaling bug for list row sub-widgets (RowWidget): the Row Designer preview now matches the real list row dimensions with accurate drag coordinates, and item / 3D player / entity sub-widgets center and scale properly without clipping glitches."
      }
    },
    "1.5.2": {
      "expr-geo-collider-parent": {
        ru: "Невидимые ячейки автохитбокса scriptcraft:geo_collider теперь хранят в своём NBT теги исходного блока: ParentBlock (логический ID, например furniture:izba_stove), ParentFacing, ParentPos и плоские ParentX/ParentY/ParentZ (с автоподтягиванием для уже поставленных блоков). Также добавлены выражения parent block of <блок> и parent location of <блок> (и формы loop-block's parent block / parent location).",
        en: "Auto-hitbox scriptcraft:geo_collider cells now store their source block metadata in NBT: ParentBlock (logical ID such as furniture:izba_stove), ParentFacing, ParentPos, and flat ParentX/ParentY/ParentZ (with lazy auto-resolution for already-placed blocks). Added ergonomic expressions parent block of <block> and parent location of <block> (plus possessive loop-block's parent block / parent location)."
      },
      "studio-schematics-editor": {
        ru: "В «❖ Редакторе» Studio появилась полноценная фича «Схематики (Постройки)» (15-й редактор): список всех .nbt файлов сервера из scriptcraft/schematics/, живое 3D-превью из цветных вокселей с поворотом и зеркалированием в реальном времени, свободная 3D-камера выделения области Pos1/Pos2 и выбора места вставки с 3D-контуром габаритов и поворотом по R, мгновенное сохранение, вставка в мир, удаление .nbt и генерация команд save/paste schematic в .sc скрипт.",
        en: "Added a full Schematics (Builds) editor to Studio's \"❖ Editor\" (15th feature): live server browser of scriptcraft/schematics/*.nbt files, real-time 3D shaded voxel preview with rotate & mirror, 3D free-cam pickers for Pos1/Pos2 capture and placement with live rotated bounding-box preview (R to rotate), instant server save/paste/delete, and one-click save/paste schematic code generation into .sc scripts."
      },
      "struct-define-region": {
        ru: "Исправлен баг в свободной 3D-камере выделения региона: нажатие ESC больше не открывает ванильное меню паузы, а корректно отменяет выделение и возвращает игрока обратно в Studio (работает и для регионов, и для схематик).",
        en: "Fixed the ESC bug in the 3D free-cam region picker: pressing ESC now cleanly cancels selection and returns straight to Studio instead of opening the vanilla Pause screen (applies to both Regions and Schematics)."
      },
      "studio-themes-scale": {
        ru: "Полностью обновлён дизайн всех контекстных меню на ПКМ в Studio (редактор кода, Проводник, Журнал и История скриптов): единая NanoVG-карточка с градиентом активной темы, мягкой тенью, верхним бликом, плавными анимациями появления и наведения, векторными иконками, секционными разделителями, красной подсветкой опасных действий и бейджами горячих клавиш справа.",
        en: "Redesigned all right-click context menus across Studio (Code Editor, Explorer, Journal, and Script History) into a unified theme-synced NanoVG component with soft shadows, specular glass highlight, smooth open & hover animations, crisp vector icons, section dividers, crimson danger styling, and right-aligned keyboard shortcut badges."
      },
      "struct-block-forms-shapes": {
        ru: "Исправлен баг формы ступенек (shape: stairs / forms: stairs=...) у кастомных и динамических (dynamic: true) блоков: раньше октанты выступающей ступени были инвертированы (накладывались внутрь базовой плиты), из-за чего хитбокс был полублоком, а после натяжения текстуры на текстурные ступеньки они превращались в полублок. Теперь все 40 вариантов ступеней (прямые, внутренние и внешние углы, нижние и перевёрнутые) имеют точную форму и хитбокс.",
        en: "Fixed a stair shape bug (shape: stairs / forms: stairs=...) on custom and dynamic (dynamic: true) blocks where the step octants were inverted into the base slab, causing a half-slab hitbox and turning textured dynamic stairs into a slab. All 40 stair variants (straight, inner/outer corners, bottom and upside-down) now build exact stair geometry and collision."
      }
    },
    "1.5.1": {
      "screen-ui-animations": {
        ru: "Скорость, сила и задержка теперь реально работают для ВСЕХ категорий UI-анимаций (hover, enter, exit, idle, text, list) в GUI, HUD, 3D-экранах и редакторе: добавлены anim_speed, hover_speed, idle_speed, list_speed, text_amp, list_amp, индивидуальные задержки (hover_delay, exit_delay, idle_delay, text_delay, list_delay) и настройка цвета анимаций anim_color (для glide, glow, shimmer, scanline, neon_border, accent_bar и др.) с выбором цвета во вкладках «Стиль» и «Анимации».",
        en: "Speed, strength, and delay now work reliably across ALL UI animation categories (hover, enter, exit, idle, text, list) in GUI, HUD, 3D World Screens, and Studio preview: added anim_speed, hover_speed, idle_speed, list_speed, text_amp, list_amp, per-animation delays (hover_delay, exit_delay, idle_delay, text_delay, list_delay), and anim_color (for glide, glow, shimmer, scanline, neon_border, accent_bar, etc.) with a color picker in both Style and Animations tabs."
      },
      "eff-console-command": {
        ru: "Исправлены дефекты и появление <none> при запуске команд и функций от консоли или игрока: пустые опциональные аргументы и null-параметры функций больше не передаются как буквальная строка <none>; execute console command и make ... execute command теперь принимают любые выражения (а также формы make console execute command, execute command ... as ..., sudo и call/run/execute function); починено запекание arg-1 и %player% в кнопках GUI и 3D-экранов.",
        en: "Fixed <none> leaks and argument defects when running commands and functions from console or players: unset optional arguments and null function text parameters no longer pass literal \"<none>\"; execute console command and make ... execute command now accept arbitrary expressions (plus make console execute command, execute command ... as ..., sudo, and call/run/execute function); fixed arg-1 and %player% baking in GUI and 3D screen buttons."
      },
      "screen-dynamic": {
        ru: "Открытые GUI-экраны (open screen) теперь автоматически обновляют глобальные переменные {var}, списки {list::*}, кастомные атрибуты и живые серверные выражения (%formatted time%, %online%, %tps%, %prefix% и др.) в реальном времени так же, как HUD; клиентские плейсхолдеры (%client_time%, %client_time_sec%, %client_date%, %client_datetime%, %fps%, %ping%) обновляются каждый кадр во всех элементах GUI (включая кнопки, списки, ползунки, переключатели и подсказки полей ввода).",
        en: "Open GUI screens (open screen) now auto-refresh global {variables}, {list::*} wildcards, custom attributes, and live server expressions (%formatted time%, %online%, %tps%, %prefix%, etc.) in real time just like HUD; client-side placeholders (%client_time%, %client_time_sec%, %client_date%, %client_datetime%, %fps%, %ping%) now update every frame across all GUI elements including buttons, lists, sliders, toggles, and input hints."
      },
      "hud-create": {
        ru: "Исправлена работа динамических ID и имён групп с никнеймами и плейсхолдерами (%player%, %loop-player%, %player's name%, {var}) в HUD, GUI и 3D-экранах: create hud, update hud, hide/show/remove hud, set text/bar и screen-команды теперь всегда раскрывают плейсхолдеры в ID и сопоставляют их без учёта регистра, включая вызовы из консоли. Также исправлено живое обновление переменных, атрибутов, полос bar и выражений в HUD при вызове из функций (p), циклов (loop-player), команд (arg-1) и на нескольких игроков (for all players).",
        en: "Fixed dynamic IDs and group names containing player nicknames or placeholders (%player%, %loop-player%, %player's name%, {var}) across HUD, GUI, and 3D World Screens: create hud, update hud, hide/show/remove hud, set text/bar, and screen actions now always resolve placeholders in IDs and match case-insensitively, including when executed from console. Also fixed live HUD auto-refresh for variables, attributes, bars, and expressions when created inside functions (p), loops (loop-player), commands (arg-1), or multi-player targets (for all players)."
      }
    },
    "1.5.0": {
      "screen-drag-groups": {
        ru: "Добавлены логические группы элементов (group \"<имя>\"), клиентский Drag & Drop (draggable, drag_handle), команды смещения групп (set offset of screen group / hud, move screen/hud group) и выражения drag x/y of — позволяет делать перетаскиваемые окна вроде кастомного чата с синхронизацией позиции HUD.",
        en: "Added element groups (group \"<name>\"), runtime Drag & Drop (draggable, drag_handle), group offset commands (set offset of screen group / hud, move screen/hud group), and drag x/y of expressions — ideal for draggable windows like custom chat synced with HUD."
      },
      "event-gui-drag": {
        ru: "Добавлены отменяемые события перетаскивания GUI: on gui drag start, on gui drag и on gui drag end с фильтром по группе/элементу и плейсхолдерами %group%, %element%, %screen%, %x%, %y%, %dx%, %dy%, %offset_x%, %offset_y%.",
        en: "Added cancellable GUI drag events: on gui drag start, on gui drag, and on gui drag end with optional group/element filters and %group%, %element%, %screen%, %x%, %y%, %dx%, %dy%, %offset_x%, %offset_y% placeholders."
      },
      "screen-gui-builder": {
        ru: "Панель «Слои» в редакторе GUI/HUD/3D получила чёткие векторные иконки в стиле Проводника, папки-группы элементов с блокировкой/скрытием/включением Drag & Drop на всю группу, перетаскивание элементов в группы и извлечение наружу, плюс карточку «Группа и Drag & Drop» в Инспекторе.",
        en: "The Layers dock in GUI/HUD/3D Editor now features crisp Explorer-style vector icons, collapsible element group folders with group-wide lock/hide/Drag & Drop toggles, drag-into/out-of group reordering, and a Group & Drag & Drop card in Properties."
      },
      "studio-anim-editor": {
        ru: "Глобально исправлены сгибания конечностей Bendy-lib для эмоций EmoteCraft / SPE (канонизация углов ±180°, ремап torso→body для v1/v2, поддержка easeBeforeKeyframe и turn); добавлены переименование анимации, настройка плавности цикла (loopBlendTicks), перетаскиваемый мышью жёлтый маркер конца анимации на таймлайне и контекстное меню «В игре» (только себе / для всех, с руками 1P / без рук).",
        en: "Globally fixed Bendy-lib limb bending for EmoteCraft / SPE emotes (±180° canonical bend interpolation, v1/v2 torso-to-body remapping, easeBeforeKeyframe and turn support); added in-editor animation rename, loop crossfade smoothing (loopBlendTicks), mouse-draggable yellow endTick marker on the timeline, and a 4-mode \"In Game\" test dropdown (self / all players, with or without 1P arms)."
      },
      "studio-themes-scale": {
        ru: "В Studio добавлены клиентские темы оформления (7 пресетов включая Emerald и Neon Moss + кастомная RGB-палитра из 6 слотов), глобальное масштабирование всей Studio и всех редакторов от 20% до 200%, встроенные тактильные звуки клавиш (тумблер в Настройках, по умолчанию ВКЛ) и Diff-анализатор в Истории скриптов с зелёной/красной подсветкой строк и ползунками прокрутки.",
        en: "Added client Studio themes (7 presets including Emerald & Neon Moss plus a 6-slot Custom RGB palette editor), global 20%–200% Studio UI scale slider across all editors, built-in keyboard UX typing sounds (enabled by default in Settings), and a green/red line Diff viewer with vertical & horizontal scrollbars in Script History."
      },
      "hud-dynamic": {
        ru: "Добавлены set offset of hud \"<группа>\" to <dx> <dy> и move hud group \"<группа>\" by <dx> <dy>: смещение сохраняется поверх повторных create hud, update hud и живых автообновлений переменных/списков.",
        en: "Added set offset of hud \"<group>\" to <dx> <dy> and move hud group \"<group>\" by <dx> <dy>: offsets persist cleanly across repeated create hud, update hud, and live variable/list refreshes."
      }
    },
    "1.4.9": {
      "eff-cancel": {
        ru: "uncancel event снимает отмену в текущем событии. Добавлена таблица возможностей для всех 70 событий.",
        en: "uncancel event clears cancellation within the current event. See the guide for all 70 events."
      },
      "event-sprint": {
        ru: "Клиент останавливает активный спринт и блокирует повторный старт с клавиши и двойным нажатием вперёд.",
        en: "The client stops an active sprint and blocks restarting by key or double-tapping forward."
      },
      "event-jump": {
        ru: "Запрет прыжка применяется до отрыва от земли, включая автопрыжок. Поддержаны ограничения движения, обзора и приседания.",
        en: "The client blocks jumps before takeoff, including auto-jump. Movement, turning and sneak restrictions are supported."
      },
      "event-cancellation": {
        ru: "Расширена отмена действий в GUI, регионах, переходах между мирами, анимациях и при использовании предметов.",
        en: "More actions can be cancelled in GUIs, regions, world transfers, animations and item use."
      },
      "expr-colors": {
        ru: "В Studio и превью GUI/HUD код &k перемешивает символы, в том числе с пользовательскими шрифтами. Код &r завершает эффект.",
        en: "Studio and GUI/HUD previews now scramble characters with &k, including custom fonts. Use &r to end the effect."
      },
      "hud-bar": {
        ru: "Полосы bar теперь принимают любые выражения и кастомные атрибуты в value/max (например attribute \"armor\" of player и attribute_max \"armor\" of player) с автообновлением в HUD; добавлены 8 форм (rect, pill, segmented, chevron, ring, radial, arc, framed), segments, thickness, color2, border, border_width, radius, trail_color и эффекты shimmer, stripes, pulse_low, glow для Vanilla и NanoVG.",
        en: "Bars now accept arbitrary expressions and custom attributes in value/max (e.g. attribute \"armor\" of player and attribute_max \"armor\" of player) with live HUD auto-refresh; added 8 bar shapes (rect, pill, segmented, chevron, ring, radial, arc, framed), segments, thickness, color2, border, border_width, radius, trail_color, and shimmer/stripes/pulse_low/glow effects in both Vanilla and NanoVG."
      },
      "screen-slider": {
        ru: "Добавлены стили ползунка slider_style (default, pill, thin, neon, ticked), цвета knob_color / track_color и флаг no_value для Vanilla и NanoVG.",
        en: "Added slider_style (default, pill, thin, neon, ticked), knob_color / track_color, and no_value in both Vanilla and NanoVG."
      },
      "screen-toggle": {
        ru: "Добавлены стили переключателя toggle_style (switch, checkbox, pill, led), плавная анимация бегунка и цвета knob_color / off_color для Vanilla и NanoVG.",
        en: "Added toggle_style (switch, checkbox, pill, led), smooth animated thumb transitions, and knob_color / off_color in both Vanilla and NanoVG."
      },
      "screen-input": {
        ru: "Добавлены стили поля ввода input_style (default, underline, pill, flat), цвет фокуса focus_color, флаг autofocus (курсор сразу в поле при открытии экрана) и отправка по Enter прямо из активного поля ввода (срабатывает элемент с key enter или событие on key enter:), с надёжной очисткой поля через set value of screen element.",
        en: "Added input_style (default, underline, pill, flat), focus_color, autofocus (focuses the input immediately on open), and pressing Enter while typing in a focused input now triggers any key enter element (or on key enter:), reliably clearing the EditBox when reset via set value of screen element."
      },
      "screen-button": {
        ru: "Добавлены стили кнопки button_style (default, outline, ghost, neon, pill) для Vanilla и NanoVG.",
        en: "Added button_style (default, outline, ghost, neon, pill) in both Vanilla and NanoVG."
      },
      "screen-slot": {
        ru: "Слоты slot теперь поддерживают полную стилизацию контейнера (bg, gradient, border, border_width, radius, shadow, blur) в Vanilla и NanoVG.",
        en: "Slots now support full box styling (bg, gradient, border, border_width, radius, shadow, blur) in both Vanilla and NanoVG."
      },
      "hud-bar-sources": {
        ru: "В HUD теперь в реальном времени обновляются ВСЕ живые выражения, переменные (включая списки {list::*} и математику вроде %round({coins::%player%})%), кастомные атрибуты, LuckPerms (%prefix%, %suffix%, %group%, %groups%, %prefix of player%), %online%, %tps%, %world%, %gamemode%, %region at player%, %amount of ...% и динамические элементы (text, bar, slot, image, player/entity, list и list from {x::*}); пакет отправляется только при фактическом изменении результата.",
        en: "HUDs now auto-refresh ALL live expressions in real time: variables (including {list::*} wildcards and math like %round({coins::%player%})%), custom attributes, LuckPerms (%prefix%, %suffix%, %group%, %groups%, %prefix of player%), %online%, %tps%, %world%, %gamemode%, %region at player%, %amount of ...%, and dynamic elements (text, bar, slot, image, player/entity, list, and list from {x::*}); packets are sent only when the output actually changes."
      },
      "struct-define-attribute": {
        ru: "Кастомные define attribute теперь регистрируются настоящими записями в ForgeRegistries.ATTRIBUTES (scriptcraft:<id>, работают с ванильным /attribute и модификаторами предметов, включая горячий /sc reload и сетевой вход); у каждого игрока/сущности теперь отдельные персональные value, min и max (set/add/remove/reset attribute_max и attribute_min, сохраняются при респавне), а выражения attribute в HUD (bar и text) обновляются мгновенно в тот же тик.",
        en: "Custom define attribute entries are now registered as real ForgeRegistries.ATTRIBUTES (scriptcraft:<id>, compatible with vanilla /attribute and item modifiers, including hot /sc reload and multiplayer handshake); each player/entity now stores its own per-entity value, min, and max (set/add/remove/reset attribute_max and attribute_min, preserved on respawn), and attribute expressions in HUD bars and text auto-refresh immediately on the same tick."
      },
      "screen-gui-builder": {
        ru: "Исправлен сбой круговой/кольцевой полосы bar в Vanilla-режиме и добавлена глобальная защита открытия и рендера Studio; исправлено превью полос bar в редакторе HUD (изолированное состояние анимации без конфликта с живым HUD, согласованные значения превью из define attribute и аккуратная подстановка %attribute ...%); в Инспекторе появились настройки всех новых форм, цветов и эффектов bar, slider, toggle, input, button и slot.",
        en: "Fixed the Vanilla circular/ring bar crash and added global Studio open/render crash recovery; fixed HUD editor bar previews (isolated animation state from live HUD, coherent preview values read from define attribute, and clean preview substitution for %attribute ...%); the Inspector now exposes all new shapes, colors, and effects for bar, slider, toggle, input, button, and slot."
      },
      "cmd-journal": {
        ru: "Все уведомления и тосты ScriptCraft теперь корректно форматируют цветовые коды (&, &#RRGGBB, <rgb(...)>) с сохранением цвета при переносе строк; при ошибке визуального редактора Studio безопасно открывается в редакторе кода.",
        en: "All ScriptCraft notifications and toasts now properly format color codes (&, &#RRGGBB, <rgb(...)>) with color preserved across wrapped lines; Studio always recovers safely to the code editor if a visual preview fails."
      },
      "cmd-reload": {
        ru: "Сообщения об ошибках парсера и рантайма стали подробнее: добавлены подсказки при опечатках команд/опций/якорей, фрагмент проблемного места, номер строки в тостах и расширенный показ текста ошибки в Журнале.",
        en: "Script parser and runtime errors are now clearer and more detailed: added fuzzy typo suggestions for actions/options/anchors, offending line snippets, :line numbers in toasts, and expanded error text in the Journal."
      }
    },
    "1.4.8": {
      "hud-bar-sources": {
        ru: "В HUD теперь в реальном времени обновляются ВСЕ живые выражения, переменные (включая списки {list::*} и математику вроде %round({coins::%player%})%), кастомные атрибуты, LuckPerms (%prefix%, %suffix%, %group%, %groups%, %prefix of player%), %online%, %tps%, %world%, %gamemode%, %region at player%, %amount of ...% и динамические элементы (text, bar, slot, image, player/entity, list и list from {x::*}); пакет отправляется только при фактическом изменении результата.",
        en: "HUDs now auto-refresh ALL live expressions in real time: variables (including {list::*} wildcards and math like %round({coins::%player%})%), custom attributes, LuckPerms (%prefix%, %suffix%, %group%, %groups%, %prefix of player%), %online%, %tps%, %world%, %gamemode%, %region at player%, %amount of ...%, and dynamic elements (text, bar, slot, image, player/entity, list, and list from {x::*}); packets are sent only when the output actually changes."
      },
      "struct-define-attribute": {
        ru: "Броня вынесена в отдельный armor.sc. Скрипт использует числовой атрибут и событие урона. Встроенный тип shield удалён.",
        en: "Armor now runs in the standalone armor.sc script using a numeric attribute and a damage handler. The built-in shield type was removed."
      },
      "studio-universal-editor": {
        ru: "В редакторе атрибутов можно проверить восстановление значения за первую минуту, перемещая указатель по шкале.",
        en: "Move the pointer across the attribute preview to inspect recovery over the first minute."
      },
      "hud-dynamic": {
        ru: "show hud element показывает элементы, созданные с hidden. При update hud выбранная видимость сохраняется.",
        en: "show hud element reveals elements created with hidden. Updating the HUD preserves their visibility."
      },
      "hud-show-hide": {
        ru: "Для hide hud element теперь можно указать игрока через to, for или from.",
        en: "hide hud element now accepts to, for or from before the player target."
      }
    },
    "1.4.7": {
      "hud-bar-sources": {
        ru: "В HUD теперь в реальном времени обновляются ВСЕ живые выражения, переменные (включая списки {list::*} и математику вроде %round({coins::%player%})%), кастомные атрибуты, LuckPerms (%prefix%, %suffix%, %group%, %groups%, %prefix of player%), %online%, %tps%, %world%, %gamemode%, %region at player%, %amount of ...% и динамические элементы (text, bar, slot, image, player/entity, list и list from {x::*}); пакет отправляется только при фактическом изменении результата.",
        en: "HUDs now auto-refresh ALL live expressions in real time: variables (including {list::*} wildcards and math like %round({coins::%player%})%), custom attributes, LuckPerms (%prefix%, %suffix%, %group%, %groups%, %prefix of player%), %online%, %tps%, %world%, %gamemode%, %region at player%, %amount of ...%, and dynamic elements (text, bar, slot, image, player/entity, list, and list from {x::*}); packets are sent only when the output actually changes."
      },
      "struct-define-attribute": {
        ru: "Редактор числовых атрибутов для игроков и мобов.",
        en: "Numeric attribute editor for players and mobs."
      },
      "struct-creative-tabs": {
        ru: "Пустые вкладки ScriptCraft больше не оставляют пропусков в инвентаре творческого режима.",
        en: "Empty ScriptCraft tabs no longer leave gaps in the creative inventory."
      },
      "cmd-reload": {
        ru: "При добавлении блоков через Studio и /sc reload сохраняются ID состояний старых блоков. Исправлена рассинхронизация чанков при повторном входе.",
        en: "Adding blocks through Studio and /sc reload preserves existing block state IDs, preventing chunk palette mismatches on reconnect."
      },
      "hud-bar": {
        ru: "Полоса здоровья понимает health of player и max health of player. Кольцо и число HP обновляются на клиенте без переменных.",
        en: "Health bars accept health of player and max health of player. Both the ring and HP label update on the client without variables."
      },
      "hud-dynamic": {
        ru: "Обновляйте элементы HUD по ID через update hud. Добавлены команды показа и скрытия отдельных элементов.",
        en: "Use update hud to change elements by ID. Added commands to show and hide individual elements."
      },
      "screen-motion": {
        ru: "В регионах и фильтрах игрока можно сочетать тряску, покачивание, пульсацию зума и волны.",
        en: "Combine shake, sway, zoom pulses and waves in regions and player filters."
      },
      "region-atmosphere-global": {
        ru: "Размытие теперь смягчает изображение без белой пелены. Обновлены оттенок света, зерно, виньетка и RGB-глитч.",
        en: "Blur now softens the scene without a white overlay. Light tint, grain, vignette and RGB glitch have also changed."
      }
    },
    "1.4.6": {
      "studio-universal-editor": {
        ru: "В Studio добавлены перетаскиваемые полосы прокрутки и предпросмотр спрайтов в FX Studio.",
        en: "Studio gained draggable scrollbars and sprite previews in FX Studio."
      },
      "screen-world-3d": {
        ru: "На 3D-экранах появились прокрутка, фильтры кликов и настройка звука нажатия.",
        en: "World screens gained scrolling, click filters and custom click sounds."
      },
      "region-atmosphere-global": {
        ru: "Глобальный регион __global__ теперь доступен в редакторе даже до первого сохранения.",
        en: "The global region __global__ now appears in the editor before the first save."
      },
      "studio-live-linter": {
        ru: "В Studio можно отключить жёлтые предупреждения линтера.",
        en: "Studio now lets you turn off yellow linter warnings."
      }
    }
  },
  categories: [
    { id: "events", ru: "События", en: "Events" },
    { id: "structures", ru: "Структуры", en: "Structures" },
    { id: "effects", ru: "Эффекты", en: "Effects" },
    { id: "nbt", ru: "NBT и теги предметов", en: "NBT & Item Tags" },
    { id: "conditions", ru: "Условия", en: "Conditions" },
    { id: "expressions", ru: "Выражения и плейсхолдеры", en: "Expressions & placeholders" },
    { id: "targets", ru: "Цели (селекторы)", en: "Targets (selectors)" },
    { id: "screen", ru: "Экраны (GUI)", en: "Screens (GUI)" },
    { id: "hud", ru: "UI / HUD", en: "UI / HUD" },
    { id: "commands", ru: "Команды мода", en: "Mod commands" },
    { id: "config", ru: "Конфиг", en: "Config" }
  ],
  entries: [
  {
    id: "event-cancellation", category: "events",
    name: { ru: "Какие события можно отменить", en: "Which events can be cancelled" },
    syntax: ["cancel event", "uncancel event"],
    desc: {
      ru: "В 1.4.9 обновите мод у сервера и клиентов. Сервер проверяет правила ввода для каждого игрока и отправляет изменения. Условие с переменной игрока, атрибутом или правами можно проверить заранее. Случайность, локальные вычисления, функции, циклы и будущие координаты требуют реального события. Для них мгновенная блокировка на клиенте не гарантируется. Учитывайте задержку сети. Удержание запрещённой кнопки может повторять событие.\n • `sprint`, `sneak`, `jump`, `move`, `turning around`, `move or turning around` — блокировка ввода. Для перемещения и поворота также есть серверный откат.\n • `key`, `key hold`, `open` — игровые привязки клавиш, горячие клавиши и Esc на экране ScriptCraft и открытие отслеживаемых меню. Системные сочетания и ввод текста остаются доступны.\n • `chat`, `command`, `break`, `place`, `pickup`, `damage`, `attack`, `shoot`, `projectile hit`, `gamemode change`, `fish`, `mount`, `dismount`, `world change` — отмена соответствующего действия через серверное событие.\n • `right click`, `left click` — взаимодействие с блоком или сущностью в отменяемом событии. Пакеты о кликах в воздухе только уведомляют.\n • `death`, `kill` — жертва выживает. Если здоровье исчерпано, остаётся 1 HP.\n • `drop`, `receive` — возврат выброшенного предмета вне креатива или изъятие прироста из инвентаря.\n • `start using`, `using`, `stop using`, `consume` — отмена этапа использования или финального эффекта предмета.\n • `item break`, `craft` — последняя единица прочности или получение результата из стандартного слота крафта.\n • `screen open`, `screen close`, `gui change`, `world screen click` — запрет открытия, восстановление закрытого экрана, откат значения или блокировка действия 3D-кнопки.\n • `enter region`, `leave region` — возврат к предыдущей позиции в том же измерении при проверке границы.\n • `npc click`, `npc attack`, `steer`, `tab complete`, `leash break` — взаимодействие с NPC, автоматическое управление, подсказки или разрыв поводка по расстоянию. Сломанная опора не восстанавливается.\n • `player animation start`, `geo entity animation start`, `geo block animation start`, `geo item animation start` — прямой запуск сервером до отправки клиенту. Автопереход nextAnimation на клиенте только сообщает о старте.\n • `join`, `first join`, `quit` — скрывается сообщение. Соединение не меняется.\n • `key release`, `close`, `respawn`, `load`, `unload`, `server start`, `server stop`, `player animation finish`, `geo entity animation finish`, `geo block animation finish`, `geo item animation finish`, `resource download start`, `resource download`, `resource download finish`, `resource reload start`, `resource reload`, `resource reload finish` — уведомления. Операцию уже нельзя остановить этим обработчиком.",
      en: "Update the server and clients to the same 1.4.9 build. The server checks input rules per player and sends changes. Player variables, attributes and permissions can be checked ahead of time. Randomness, local calculations, functions, loops and future coordinates require a real event and cannot guarantee immediate client blocking. Allow for network latency. Holding a blocked control can repeat the event.\n • `sprint`, `sneak`, `jump`, `move`, `turning around`, `move or turning around` — input blocking. Movement and turning also support server rollback.\n • `key`, `key hold`, `open` — game bindings, hotkeys and Esc in ScriptCraft screens and opening watched menus. System shortcuts and text input remain available.\n • `chat`, `command`, `break`, `place`, `pickup`, `damage`, `attack`, `shoot`, `projectile hit`, `gamemode change`, `fish`, `mount`, `dismount`, `world change` — veto the corresponding server action.\n • `right click`, `left click` — cancellable block or entity interactions. Air click reports are notifications.\n • `death`, `kill` — the victim survives with 1 HP if health reached zero.\n • `drop`, `receive` — return a tossed item outside creative mode or remove the inventory increase.\n • `start using`, `using`, `stop using`, `consume` — veto an item use stage or its final effect.\n • `item break`, `craft` — preserve the last durability point or prevent taking a standard crafting result.\n • `screen open`, `screen close`, `gui change`, `world screen click` — prevent opening, restore a closed screen, revert an input or block a 3D button action.\n • `enter region`, `leave region` — return to the previous position in the same dimension at the boundary check.\n • `npc click`, `npc attack`, `steer`, `tab complete`, `leash break` — NPC interactions, automatic steering, suggestions or a distance-based leash break. A destroyed anchor stays destroyed.\n • `player animation start`, `geo entity animation start`, `geo block animation start`, `geo item animation start` — direct server starts before sending to clients. Client nextAnimation chaining only reports a start.\n • `join`, `first join`, `quit` — suppress the message only. The connection is unaffected.\n • `key release`, `close`, `respawn`, `load`, `unload`, `server start`, `server stop`, `player animation finish`, `geo entity animation finish`, `geo block animation finish`, `geo item animation finish`, `resource download start`, `resource download`, `resource download finish`, `resource reload start`, `resource reload`, `resource reload finish` — notifications. The handler cannot veto the operation."
    },
    example: `on jump:
	cancel event
	if player is op:
		uncancel event

on sprint:
	if {-rest::%player%} is set:
		cancel event`,
    since: "1.4.9", related: ["eff-cancel","event-jump","event-sprint","event-key","event-screen-open","event-consume"]
  },
  {
    id: "event-join", category: "events",
    name: { ru: "Вход игрока", en: "Player join" },
    syntax: ["on join:"],
    desc: {
      ru: "Срабатывает каждый раз, когда игрок заходит на сервер. Внутри `player` — зашедший игрок, `%player%` — ник, `%uuid%` — UUID, `%online%` — текущий онлайн. Можно объединять с загрузкой скрипта: `on join or load:` (тогда при `/sc reload` код выполнится для всех, кто уже онлайн).",
      en: "Fires every time a player joins the server. Inside, `player` is the joining player, `%player%` is their name, `%uuid%` is their UUID, and `%online%` is the online count. Can be combined with script load: `on join or load:` (runs on `/sc reload` for everyone already online)."
    },
    example: `# Приветствие и счётчик входов
on join:
	add 1 to {joins::%uuid%}
	send "&aПривет, %player%! &7Это твой вход #%{joins::%uuid%}%" to player
	broadcast "&7[+] &f%player% &7зашёл (онлайн: %online%)"

# Выдача HUD при входе и при /sc reload
on join or load:
	create hud "stats" for player:
		text "&eМонет: %{coins::%player%}%" at 6 6 anchor top_left shadow`,
    since: "0.1.0", related: ["event-quit","event-load","ph-player","eff-send","eff-broadcast"]
  },
  {
    id: "event-quit", category: "events",
    name: { ru: "Выход игрока", en: "Player quit" },
    syntax: ["on quit:"],
    desc: {
      ru: "Срабатывает, когда игрок выходит с сервера. Внутри `player` — вышедший игрок. Удобно очищать временные переменные `{-...}` и игровые сессии. Можно объединять с выгрузкой скрипта: `on quit or unload:`.",
      en: "Fires when a player leaves the server. Inside, `player` is the leaving player. Great for cleaning up temporary `{-...}` variables and game sessions. Can be combined with unload: `on quit or unload:`."
    },
    example: `# Оповещение и очистка временных данных
on quit:
	delete {-arena::%player%}
	delete {-pm-target::%player%}
	broadcast "&7[-] &f%player% &7вышел с сервера"

# Очистка и при выходе, и при /sc reload
on quit or unload:
	delete {-session::%player%}`,
    since: "0.1.0", related: ["event-join","event-unload"]
  },
  {
    id: "event-load", category: "events",
    name: { ru: "Загрузка скрипта", en: "Script load" },
    syntax: [
      "on load:",
      "on script load:"
    ],
    desc: {
      ru: "Один раз, когда этот скрипт загружен: старт сервера, `/sc reload` и `/sc enable`. Игрока нет — `all players` или `broadcast`. Несколько событий в одной строке пишутся через `or`: `on join or load:` выполнится и при входе, и при загрузке для каждого, кто уже онлайн.",
      en: "Once, when this script is loaded: server start, `/sc reload` and `/sc enable`. There is no player — use `all players` or `broadcast`. Several events on one line are joined with `or`: `on join or load:` runs on join and, on load, for everyone already online."
    },
    example: `# Инициализация настроек при загрузке скрипта
on load:
	if {server_motd} is not set:
		set {server_motd} to "&6Добро пожаловать на сервер!"
	broadcast "&7[ScriptCraft] Скрипт %script% загружен"

# Показ HUD всем, кто уже онлайн, и каждому новому игроку
on join or load:
	create hud "coins" for player:
		text "&eМонеты: %{coins::%player%}%" at 6, 6 anchor top_left shadow`,
    since: "0.1.5", related: ["event-unload","event-join","hud-create","cmd-disable"]
  },
  {
    id: "event-unload", category: "events",
    name: { ru: "Выгрузка скрипта", en: "Script unload" },
    syntax: [
      "on unload:",
      "on script unload:"
    ],
    desc: {
      ru: "Перед выгрузкой: `/sc disable`, перед `/sc reload` и при остановке сервера. Игрока нет. HUD этого скрипта при `/sc disable` убирается сам. Через `or` можно добавить выход: `on quit or unload:`.",
      en: "Before unload: `/sc disable`, before `/sc reload` and on server stop. There is no player. This script's HUD is removed on `/sc disable`. `or` can add quit: `on quit or unload:`."
    },
    example: `# Сохранение или очистка при выключении скрипта
on unload:
	delete {-temp_event::*}
	broadcast "&7Скрипт %script% выключен"

# Уборка временных состояний и при выходе игрока, и при перезагрузке
on quit or unload:
	delete {-duel::%player%}`,
    since: "0.1.5", related: ["event-load","event-quit","cmd-disable","event-server-lifecycle"]
  },
  {
    id: "event-server-lifecycle", category: "events",
    name: { ru: "Старт и остановка сервера", en: "Server start & stop" },
    syntax: [
      "on server start:",
      "on server load:   |   on server started:   |   on server ready:",
      "on server stop:",
      "on server stopping:   |   on server shutdown:"
    ],
    desc: {
      ru: "Жизненный цикл самого сервера (в отличие от `on load:` / `on unload:`, эти события **не срабатывают** при `/sc reload`!).\n• `on server start:` срабатывает один раз, когда сервер, миры, переменные и скрипты полностью прогрузились и готовы к входу игроков.\n• `on server stop:` срабатывает один раз при остановке сервера **до** сохранения переменных `variables.json` и выгрузки скриптов — удобно сбрасывать активные сессии, сохранять итоги и оповещать игроков.",
      en: "Lifecycle events of the server itself (unlike `on load:` / `on unload:`, these **do not re-fire** on `/sc reload`!).\n• `on server start:` fires once when the server, worlds, variables, and scripts have fully finished loading and are ready for players.\n• `on server stop:` fires once during server shutdown **before** `variables.json` is saved and scripts unload — ideal for resetting active matches, persisting stats, and announcing shutdown."
    },
    example: {
      ru: `# Инициализация мира и лог один раз при запуске сервера (не повторяется при /sc reload)
on server start:
	set {server_boots} to ({server_boots} + 1)
	if {spawn_loc} is not set:
		set {spawn_loc} to location(0, 64, 0, "minecraft:overworld")
	clear {-active_match::*}
	log "[Server] Сервер запущен (запуск #%{server_boots}%), все миры готовы!"

# Безопасное завершение активных игр и оповещение при выключении сервера
on server stop:
	broadcast "&c[Сервер] Идёт плановая остановка сервера — данные сохранены!"
	clear {-active_match::*}
	set {last_shutdown} to formatted datetime
	log "[Server] Остановка сервера в %{last_shutdown}%"`,
      en: `# One-time world setup & boot counter on server startup (does not re-run on /sc reload)
on server start:
	set {server_boots} to ({server_boots} + 1)
	if {spawn_loc} is not set:
		set {spawn_loc} to location(0, 64, 0, "minecraft:overworld")
	clear {-active_match::*}
	log "[Server] Server booted (boot #%{server_boots}%), all worlds ready!"

# Clean match shutdown & announcement before variables are saved
on server stop:
	broadcast "&c[Server] Scheduled shutdown in progress — data saved!"
	clear {-active_match::*}
	set {last_shutdown} to formatted datetime
	log "[Server] Shutting down at %{last_shutdown}%"`
    },
    since: "1.3.3", related: ["event-load","event-unload","expr-real-time"]
  },
  {
    id: "event-death", category: "events",
    name: { ru: "Смерть", en: "Death" },
    syntax: [
      "on death:",
      "on player death:"
    ],
    desc: {
      ru: "Срабатывает при смерти игрока. Плейсхолдеры: `%attacker%` — кто убил (ник игрока, id моба или `<none>`), `%cause%` — причина смерти (`player`, `mob`, `arrow`, `fall`, `lava`, `inFire`, `onFire`, `drown`, `starve`, `magic`, `wither`, `explosion`, `lightningBolt`, `outOfWorld`, `cramming`, `freeze`). `cancel event` отменяет смерть (можно сделать тотем или спасение).",
      en: "Fires when a player dies. Placeholders: `%attacker%` — killer (player name, mob id or `<none>`), `%cause%` — death cause (`player`, `mob`, `arrow`, `fall`, `lava`, `inFire`, `onFire`, `drown`, `starve`, `magic`, `wither`, `explosion`, `lightningBolt`, `outOfWorld`, `cramming`, `freeze`). `cancel event` prevents death."
    },
    example: `# Статистика смертей и награда убийце
on death:
	add 1 to {deaths::%player%}
	broadcast "&c☠ %player% погиб (%cause%)"
	if %attacker% is not "<none>":
		send "&7Тебя убил: &c%attacker%" to player

# Защита VIP-игроков от смерти от падения
on death:
	if %cause% is "fall":
		if player has permission "vip.nofall":
			cancel event
			set health of player to 4
			send "&aСпасение от падения сработало!" to player`,
    since: "0.2.0", related: ["event-respawn","eff-cancel","event-damage","ph-event"]
  },
  {
    id: "event-respawn", category: "events",
    name: { ru: "Возрождение", en: "Respawn" },
    syntax: [
      "on respawn:",
      "on player respawn:"
    ],
    desc: {
      ru: "Срабатывает, когда игрок возродился после смерти. `cancel event` это событие не отменяет. Удобно выдавать стартовые эффекты, восстанавливать скорость или телепортировать на спавн арены.",
      en: "Fires when a player respawns after dying. `cancel event` does not cancel this event. Useful for re-applying effects, restoring speed, or teleporting to an arena spawn."
    },
    example: `# Полное восстановление и защита на 5 секунд
on respawn:
	heal player
	feed player
	give player effect resistance for 5 seconds level 2
	send "&aВы возродились с временной защитой!" to player

# Возврат в лобби после смерти
on respawn:
	if {lobby} is set:
		teleport player to {lobby}`,
    since: "0.2.0", related: ["event-death","eff-heal","eff-feed"]
  },
  {
    id: "event-chat", category: "events",
    name: { ru: "Чат", en: "Chat" },
    syntax: [
      "on chat:",
      "on player chat:"
    ],
    desc: {
      ru: "Срабатывает, когда игрок отправляет сообщение в чат. Текст сообщения доступен как `%message%` и выражение `message` (работает с `contains`, `starts with`, `ends with`). `cancel event` отменяет стандартную отправку сообщения.",
      en: "Fires when a player sends a chat message. The text is available as `%message%` and the `message` expression (works with `contains`, `starts with`, `ends with`). `cancel event` blocks vanilla chat delivery."
    },
    example: `# Глобальный чат через "!" и локальный по умолчанию
on chat:
	if message starts with "!":
		cancel event
		broadcast "&6[Глобал] &f%player%: &e%message%"
	else if message contains "спам" or "реклама":
		cancel event
		send "&cЗапрещённое слово в чате!" to player

# Быстрый ответ на слово
on chat:
	if message is "ping":
		cancel event
		send "&aПонг!" to player`,
    since: "0.2.0", related: ["eff-cancel","eff-send","ph-event"]
  },
  {
    id: "event-break", category: "events",
    name: { ru: "Сломать блок", en: "Block break" },
    syntax: [
      "on break:",
      "on block break:",
      "on mine:",
      "on break block:"
    ],
    desc: {
      ru: "Срабатывает, когда игрок ломает блок. Плейсхолдеры: `%block%` — id блока (`minecraft:diamond_ore`, `mypack:crystal_block`), `%x%`, `%y%`, `%z%` — целочисленные координаты блока. `cancel event` запрещает ломание.",
      en: "Fires when a player breaks a block. Placeholders: `%block%` — block id (`minecraft:diamond_ore`, `mypack:crystal_block`), `%x%`, `%y%`, `%z%` — integer block coordinates. `cancel event` prevents breaking."
    },
    example: `# Награда за добычу руды
on break:
	if %block% is "minecraft:diamond_ore" or "minecraft:deepslate_diamond_ore":
		add 10 to {coins::%player%}
		send "&b+10 монет за алмазную руду (%x% %y% %z%)" to player

# Запрет ломать бедрок и спавнеры не-операторам
on break:
	if %block% is "minecraft:spawner":
		if player is not op:
			cancel event
			send "&cСпавнеры ломать нельзя!" to player`,
    since: "0.2.0", related: ["event-place","eff-cancel","ph-event"]
  },
  {
    id: "event-place", category: "events",
    name: { ru: "Поставить блок", en: "Block place" },
    syntax: [
      "on place:",
      "on block place:",
      "on place block:"
    ],
    desc: {
      ru: "Срабатывает, когда игрок ставит блок. Плейсхолдеры: `%block%` — id поставленного блока, `%x%`, `%y%`, `%z%` — координаты. `cancel event` запрещает установку блока.",
      en: "Fires when a player places a block. Placeholders: `%block%` — placed block id, `%x%`, `%y%`, `%z%` — coordinates. `cancel event` prevents placement."
    },
    example: `# Эффект при установке кастомного блока
on place:
	if %block% is "mypack:crystal_block":
		play sound block.amethyst_block.place at %x% %y% %z%
		spawn particle happy_villager at %x% %y% %z% count 12

# Запрет ставить TNT обычным игрокам
on place:
	if %block% is "minecraft:tnt":
		if player is not op:
			cancel event
			send "&cTNT запрещён на сервере!" to player`,
    since: "0.2.0", related: ["event-break","eff-cancel","ph-event","eff-sound"]
  },
  {
    id: "event-right-click", category: "events",
    name: { ru: "ПКМ (блок, воздух, сущность и фильтры)", en: "Right click (block, air, entity & filters)" },
    syntax: [
      "on right click:",
      "on right click block:",
      "on right click air:",
      "on right click entity:",
      "on right click with \"<item>\":",
      "on right click on \"<block | entity>\":"
    ],
    desc: {
      ru: "ПКМ основной рукой по **блоку**, **воздуху** (как с предметом, так и пустой рукой!) или **сущности** (обновлено и исправлено в **v1.4.1**):\n• **Поддержка всех сценариев:** срабатывает на обычные блоки, мультиблочные 3D-коллайдеры GeckoLib (автоматически определяя родительский блок и его координаты), сущности (включая ArmorStand и кастомные мобы с `EntityInteractSpecific`), клик по воздуху с предметом (`RightClickItem`) и пустой рукой (синхронизируется клиентом ScriptCraft), с защитой от двойного срабатывания в один тик.\n• **Фильтры в заголовке:** `on right click block:`, `on right click air:`, `on right click entity:`, `on right click with \"<item>\":` (или `holding`), `on right click on \"<block|entity>\":`.\n• **Плейсхолдеры и выражения:** `%block%` (`minecraft:air` для воздуха), `%item%`, `%x%`, `%y%`, `%z%`, `%world%`, `%face%`, `clicked block`, `clicked entity`, `clicked player` (`%clicked_entity%`, `%clicked_player%`). `cancel event` отменяет взаимодействие.",
      en: "Main-hand right click on a **block**, **empty air** (both holding an item and with an empty hand!), or **entity** (fixed & expanded in **v1.4.1**):\n• **Full Coverage:** fires on blocks, multi-block 3D GeckoLib colliders (automatically resolving the parent `ScriptBlock` & position), entities (including ArmorStands and custom mobs via `EntityInteractSpecific`), air right-clicks with an item (`RightClickItem`), and empty-hand air right-clicks (synced by the ScriptCraft client) with per-tick deduplication.\n• **Event Filters:** `on right click block:`, `on right click air:`, `on right click entity:`, `on right click with \"<item>\":` (or `holding`), `on right click on \"<block|entity>\":`.\n• **Placeholders & Expressions:** `%block%` (`minecraft:air` on air), `%item%`, `%x%`, `%y%`, `%z%`, `%world%`, `%face%`, `clicked block`, `clicked entity`, `clicked player` (`%clicked_entity%`, `%clicked_player%`). `cancel event` cancels the interaction."
    },
    example: {
      ru: `# 1. ПКМ по конкретному блоку (работает и на мультиблочных 3D-моделях)
on right click on "minecraft:chest":
	cancel event
	send "&eСундук закрыт на ключ!" to player

# 2. ПКМ в воздух с предметом или пустой рукой
on right click air:
	send "&bКлик в воздух! В руке: %item%" to player

# 3. ПКМ с конкретным предметом
on right click with "minecraft:stick":
	send "&aМагическая палочка активирована!" to player

# 4. ПКМ по сущности (включая ArmorStand и жителей)
on right click entity:
	if clicked player is set:
		send "&bВы кликнули по игроку %clicked_player%" to player
	else if clicked entity is "minecraft:villager":
		cancel event
		send "&6Открыт магазин торговца!" to player`,
      en: `# 1. Right click a specific block (works on multi-block 3D models too)
on right click on "minecraft:chest":
	cancel event
	send "&eThis chest is locked!" to player

# 2. Right click empty air (with an item or empty hand)
on right click air:
	send "&bAir click! Held item: %item%" to player

# 3. Right click while holding a specific item
on right click with "minecraft:stick":
	send "&aMagic wand activated!" to player

# 4. Right click an entity (including ArmorStands & villagers)
on right click entity:
	if clicked player is set:
		send "&bYou clicked player %clicked_player%" to player
	else if clicked entity is "minecraft:villager":
		cancel event
		send "&6Opened merchant shop!" to player`
    },
    since: "1.4.1", related: ["event-left-click","eff-cancel","ph-event"]
  },
  {
    id: "event-left-click", category: "events",
    name: { ru: "ЛКМ (по блоку или воздуху, включая Приключение)", en: "Left click (block or air, including Adventure)" },
    syntax: [
      "on left click:",
      "on leftclick:",
      "on left click block:",
      "on left click air:"
    ],
    desc: {
      ru: "ЛКМ основной рукой по блоку или воздуху — работает во **всех игровых режимах**, включая **Приключение (`adventure`)**, Выживание и Креатив!\n• `on left click:` — срабатывает и по блоку, и по воздуху.\n• `on left click block:` — только при клике по реальному блоку.\n• `on left click air:` — только при взмахе ЛКМ в пустоту.\n• Плейсхолдеры: `%block%` — ID блока (при клике в воздух равен `\"minecraft:air\"`), `%x%`, `%y%`, `%z%` — координаты блока (или игрока при клике по воздуху). `cancel event` отменяет разрушение/взаимодействие с блоком.",
      en: "Main-hand left click on a block or empty air — works reliably across **all game modes**, including **Adventure (`adventure`)**, Survival, and Creative!\n• `on left click:` — fires on both blocks and empty air.\n• `on left click block:` — fires only when clicking a block.\n• `on left click air:` — fires only when swinging at empty air.\n• Placeholders: `%block%` is the block ID (`\"minecraft:air\"` when clicking air), `%x%`, `%y%`, `%z%` are block coordinates (or player coordinates on air). `cancel event` cancels block interaction/breaking."
    },
    example: {
      ru: `# Работает в Выживании, Креативе и Приключении (adventure)!
on left click block:
	if player is holding stick:
		cancel event
		send "&7Блок: &f%block% &7на &e%x% %y% %z%" to player

# Кастомная атака / способность по ЛКМ в воздух или по блоку
on left click:
	if player is holding blaze_rod:
		play sound entity.blaze.shoot at player with volume 0.8 pitch 1.2
		spawn particle flame at player count 12`,
      en: `# Works in Survival, Creative, and Adventure mode!
on left click block:
	if player is holding stick:
		cancel event
		send "&7Block: &f%block% &7at &e%x% %y% %z%" to player

# Custom ability / swing attack on left click (air or block)
on left click:
	if player is holding blaze_rod:
		play sound entity.blaze.shoot at player with volume 0.8 pitch 1.2
		spawn particle flame at player count 12`
    },
    since: "0.2.0", related: ["event-right-click","event-break","event-attack","eff-cancel","ph-event"]
  },
  {
    id: "event-drop", category: "events",
    name: { ru: "Выбросить предмет", en: "Drop item" },
    syntax: [
      "on drop:",
      "on drop item:",
      "on item drop:"
    ],
    desc: {
      ru: "Игрок выбрасывает предмет (Q). `%item%` — id предмета. Вне креатива `cancel event` возвращает его в инвентарь. Если скрипт занял освободившееся место, остаток выпадает.",
      en: "A player tosses an item (Q). `%item%` is the item ID. Outside creative mode, `cancel event` returns the item to inventory. If a handler filled the space, any remainder drops."
    },
    example: `# Запрет выбрасывать ценные предметы
on drop:
	if %item% is "minecraft:diamond" or "minecraft:netherite_ingot":
		cancel event
		send "&cЦенные предметы нельзя выбрасывать!" to player

# Логирование выброшенных предметов
on drop:
	log "%player% выбросил %item%"`,
    since: "0.2.0", related: ["event-pickup","eff-cancel","eff-drop","ph-event"]
  },
  {
    id: "event-pickup", category: "events",
    name: { ru: "Подобрать предмет", en: "Pick up item" },
    syntax: [
      "on pickup:",
      "on pick up:",
      "on item pickup:"
    ],
    desc: {
      ru: "Игрок поднял предмет с земли, ещё до инвентаря. `%item%` — id предмета. `cancel event` не даёт ему попасть в инвентарь. `on receive` при этом срабатывает отдельно, уже когда число в инвентаре выросло.",
      en: "The player picked an item up off the ground, before it enters the inventory. `%item%` is the item id. `cancel event` keeps it out of the inventory. `on receive` still fires on its own, once the inventory count has grown."
    },
    example: `# Запрет подбирать предметы в режиме наблюдателя / гостям
on pickup:
	if player is in group "guest":
		cancel event
		send action bar "&cГости не могут подбирать предметы" to player

# Уведомление о подборе редкого предмета
on pickup:
	if %item% is "minecraft:nether_star":
		play sound entity.player.levelup to player
		broadcast "&6%player% подобрал Звезду Незера!"`,
    since: "0.2.0", related: ["event-drop","event-receive","eff-cancel","ph-event"]
  },
  {
    id: "event-receive", category: "events",
    name: { ru: "Получение предмета", en: "Item received" },
    syntax: ["on receive:"],
    desc: {
      ru: "В инвентаре стало больше этого предмета: подбор с земли, `give`, сундук, крафт, торговля, креатив. `%item%` — id, `%amount%` — на сколько выросло число. Перекладывание из слота в слот сумму не меняет и событие не поднимает. Первый снимок при входе молчит, вещи с диска не считаются добычей. `cancel event` забирает эту добавку обратно. Предмет уже лежит в инвентаре, когда событие бежит. Курсор и эндер-сундук не считаются. `on pickup` при подборе с земли срабатывает отдельно, ещё до инвентаря. Предметы, которые выдал сам обработчик `on receive`, вторым событием не приходят.",
      en: "The inventory total of an item grew: a ground pickup, `give`, a chest, crafting, trading, creative. `%item%` is the id, `%amount%` is how many were added. Moving a stack between slots does not change the total, so it does not fire. The first snapshot on join is silent, so items loaded from disk do not count. `cancel event` removes that added amount. The item is already in the inventory when the event runs. The cursor and the ender chest are not counted. `on pickup` still fires on its own for a ground item, before it enters the inventory. Items the `on receive` handler itself gives do not fire a second time."
    },
    example: `# Уведомление и запрет запрещённого предмета
on receive:
	if %item% is "minecraft:bedrock":
		cancel event
		send "&cБедрок запрещён в инвентаре!" to player

# Квест: собрать 16 алмазов
on receive:
	if %item% is "minecraft:diamond":
		add %amount% to {quest_diamonds::%player%}
		send action bar "&bАлмазов собрано: %{quest_diamonds::%player%}%/16" to player`,
    since: "0.3.7", related: ["event-pickup","eff-cancel","eff-give-item","ph-event"]
  },
  {
    id: "event-key", category: "events",
    name: { ru: "Клавиша (нажатие / отпускание / удержание)", en: "Key press / release / hold" },
    syntax: [
      "on key <key>:",
      "on key <key> in screen [\"<title>\"]:",
      "on key release <key> [in screen [\"<title>\"]]:",
      "on key hold <key> [in screen [\"<title>\"]]:",
      "on any key [in screen [\"<title>\"]]:"
    ],
    desc: {
      ru: "Обработка физических клавиш (независимо от раскладки клавиатуры RU/EN): `a-z`, `0-9`, `f1-f12`, `space`, `escape`, `tab`, `enter`, `backspace`, `delete`, стрелки (`up`, `down`, `left`, `right`), `lshift`, `rshift`, `lctrl`, `rctrl`, `lalt`, `ralt`, `grave`, либо `any` (любая клавиша). Работает как в игре, так и при открытом кастомном экране (`open screen`). Добавка `in screen` (или `in screen \"Змейка\"`) фильтрует событие только когда открыт кастомный экран. `on key release` срабатывает при отпускании, `on key hold` — каждый тик (20 раз/сек), пока клавиша зажата. В открытом GUI нажатия поглощаются и не передаются стандартному управлению Minecraft (а `cancel event` в `on key escape in screen:` запрещает закрытие экрана по Esc). Плейсхолдеры: `%key%` — клавиша, `%screen%` — заголовок открытого экрана (или `none`).\nВ игре `cancel event` для `on key` и `on key hold` подавляет игровую привязку этой клавиши. Для блокировки самого действия используйте `on sprint` или `on jump`.",
      en: "Physical key handling (independent of OS keyboard layout): `a-z`, `0-9`, `f1-f12`, `space`, `escape`, `tab`, `enter`, `backspace`, `delete`, arrows (`up`, `down`, `left`, `right`), `lshift`, `rshift`, `lctrl`, `rctrl`, `lalt`, `ralt`, `grave`, or `any`. Works both in normal gameplay and while a custom `open screen` GUI is open. Adding `in screen` (or `in screen \"Snake\"`) filters the event to when that screen is open. `on key release` fires when released, `on key hold` fires every tick (20 TPS) while held down. Inside an open GUI, keys are consumed so vanilla binds don't trigger (and `cancel event` inside `on key escape in screen:` prevents closing the screen with Esc). Placeholders: `%key%` and `%screen%`.\nDuring gameplay, cancelling `on key` or `on key hold` suppresses that key binding. Use `on sprint` or `on jump` to block the action across bindings."
    },
    example: `# Управление в мини-игре внутри экрана
on key w in screen "Змейка":
	MoveSnake(player, "up")

on key hold d in screen "Змейка":
	StepRight(player)

# Запрет закрывать экран по Escape
on key escape in screen "Выбор класса":
	cancel event
	send action bar "&cСначала выберите класс!" to player

# Быстрое меню по клавише G в обычной игре
on key g:
	if player has screen open:
		stop
	make player execute command "menu"`,
    since: "0.3.7", related: ["eff-cancel","event-open","event-screen-open","screen-button","ph-event"]
  },
  {
    id: "event-screen-open", category: "events",
    name: { ru: "Открытие и закрытие экрана скрипта", en: "Custom screen open & close" },
    syntax: [
      "on screen open [\"<title>\"]:",
      "on screen close [\"<title>\"]:"
    ],
    desc: {
      ru: "Срабатывает, когда у игрока открывается (`on screen open:`) или закрывается (`on screen close:`) кастомный GUI-экран (`open screen`). Можно указать конкретный заголовок в кавычках. При закрытии экрана (по Esc, кнопке `close`, эффекту `close screen` или выходу игрока) автоматически очищаются все зажатые клавиши и колбэки этого экрана. Плейсхолдер `%screen%` — заголовок экрана.\nПри отмене открытия клиент не получает новый экран. При отмене закрытия экран открывается снова.",
      en: "Fires when a custom `open screen` GUI opens (`on screen open:`) or closes (`on screen close:`) for a player. You may filter by screen title in quotes. When the screen closes (via Esc, a `close` button, `close screen` or disconnect), all held keys and button callbacks for that screen are automatically cleaned up. `%screen%` is the screen title.\nCancelling open prevents sending the new screen. Cancelling close reopens it."
    },
    example: `# Лог открытия и очистка при закрытии игры
on screen open "Змейка":
	play sound ui.button.click to player

on screen close "Змейка":
	delete {-snake::%player%::*}
	send "&7Игра «%screen%» завершена!" to player`,
    since: "0.6.2", related: ["eff-cancel","eff-open-screen","event-key"]
  },
  {
    id: "event-open", category: "events",
    name: { ru: "Открытие и замена ванильных меню / TAB", en: "Menu open & vanilla UI / TAB replacement" },
    syntax: [
      "on open <menu>:",
      "on open menu <menu>:",
      "on open pause:   |   on open chat:   |   on open death:   |   on open tab:",
      "on close tab:   |   on tab close:",
      "on open any:"
    ],
    desc: {
      ru: "Перехватывает открытие любого ванильного экрана или оверлея TAB (`%menu%`).\n• **Контейнеры (`any`):** `inventory` (E — также ловит `creative_inventory`), `creative_inventory`, `chest` (также `ender_chest`), `ender_chest`, `shulker`, `barrel`, `crafting`, `furnace` (также `blast_furnace`, `smoker`), `blast_furnace`, `smoker`, `dispenser` (также `dropper`), `dropper`, `anvil`, `enchanting`, `brewing`, `villager`, `hopper`, `horse`, `beacon`, `smithing`, `grindstone`, `loom`, `cartography`, `stonecutter`, `lectern`.\n• **Системные UI (v1.3.3–v1.4.0 — указываются явно):** `pause` / `esc` (меню паузы), `chat` (чат по T / `/`), `death` / `died` (экран смерти + кнопка `run \"vanilla:respawn\"`), `tab` / `player_list` (список игроков по TAB + `on close tab:`), `advancements`, `stats`, `social` (P), `sleep` (кровать), `options`, `controls`, `video`, `sound`, `language`, `resource_packs`, `skin_customization`, `chat_settings`, `command_block`, `book`, `sign`.\n• `cancel event` мгновенно блокирует ванильный экран/TAB на клиенте, позволяя открыть взамен свой `open screen` или `create hud`. В **Studio GUI/HUD Editor** открывается 2-колоночный выбор **Замена: Ванильные меню (14) и Ванильный HUD (8)** с мгновенной генерацией готовых шаблонов.\nЗаранее проверяемое условие `if` учитывается для конкретного игрока.",
      en: "Intercepts any vanilla screen or the TAB player list overlay (`%menu%`).\n• **Containers (`any`):** `inventory` (E — also matches `creative_inventory`), `creative_inventory`, `chest` (also `ender_chest`), `ender_chest`, `shulker`, `barrel`, `crafting`, `furnace` (also `blast_furnace`, `smoker`), `blast_furnace`, `smoker`, `dispenser` (also `dropper`), `dropper`, `anvil`, `enchanting`, `brewing`, `villager`, `hopper`, `horse`, `beacon`, `smithing`, `grindstone`, `loom`, `cartography`, `stonecutter`, `lectern`.\n• **System UIs (v1.3.3–v1.4.0 — explicit name required):** `pause` / `esc` (ESC pause menu), `chat` (T / `/` chat screen), `death` / `died` (death screen + `run \"vanilla:respawn\"`), `tab` / `player_list` (TAB player list + `on close tab:`), `advancements`, `stats`, `social` (P), `sleep` (bed screen), `options`, `controls`, `video`, `sound`, `language`, `resource_packs`, `skin_customization`, `chat_settings`, `command_block`, `book`, `sign`.\n• `cancel event` blocks the vanilla screen/TAB immediately on the client so you can open your own `open screen` or `create hud`. **Studio GUI/HUD Editor** includes a 2-column **Replace: Vanilla Menus (14) & Vanilla HUD (8)** picker with 1-click preset generation.\nPredictable `if` conditions are checked per player."
    },
    example: {
      ru: `# Замена ESC меню на кастомное с рабочими кнопками ванильных настроек
on open pause:
	cancel event
	open screen "Меню паузы" to player:
		box at 0 0 size 200x150 anchor center color #E60B1220 border #38BDF8 radius 8 blur
		text "&#38BDF8&l✦ ПАУЗА ✦" at 0 -54 anchor center shadow
		button "Продолжить" at 0 -22 size 150x20 anchor center close
		button "Настройки..." at 0 4 size 150x20 anchor center run "vanilla:options"
		button "&cВыйти" at 0 36 size 150x20 anchor center run "vanilla:disconnect"

# Свой список игроков на удержании TAB (HUD)
on open tab:
	cancel event
	create hud "custom_tab" for player:
		box at 0 14 size 240x120 anchor top color #D80B1220 border #38BDF8 radius 8
		text "&#38BDF8&lОНЛАЙН &7(%online%/%max_players%)" at 0 24 anchor top shadow
		text "&f%online_players%" at 0 46 anchor top shadow

on close tab:
	remove hud "custom_tab" for player`,
      en: `# Custom ESC pause menu with working vanilla Settings & Disconnect buttons
on open pause:
	cancel event
	open screen "Pause Menu" to player:
		box at 0 0 size 200x150 anchor center color #E60B1220 border #38BDF8 radius 8 blur
		text "&#38BDF8&l✦ GAME MENU ✦" at 0 -54 anchor center shadow
		button "Back to Game" at 0 -22 size 150x20 anchor center close
		button "Options..." at 0 4 size 150x20 anchor center run "vanilla:options"
		button "&cDisconnect" at 0 36 size 150x20 anchor center run "vanilla:disconnect"

# Custom TAB player list HUD while holding TAB
on open tab:
	cancel event
	create hud "custom_tab" for player:
		box at 0 14 size 240x120 anchor top color #D80B1220 border #38BDF8 radius 8
		text "&#38BDF8&lONLINE &7(%online%/%max_players%)" at 0 24 anchor top shadow
		text "&f%online_players%" at 0 46 anchor top shadow

on close tab:
	remove hud "custom_tab" for player`
    },
    since: "0.3.7", related: ["vanilla-ui-replace","event-key","eff-cancel","eff-open-screen","hud-vanilla"]
  },
  {
    id: "event-damage", category: "events",
    name: { ru: "Урон (игроки и любые сущности)", en: "Damage (Players & Entities)" },
    syntax: [
      "on damage:",
      "on hurt:",
      "on player damage:",
      "on damage of <player | mob | entity_id>:",
      "on damage by player:",
      "set [event] damage to <number>"
    ],
    desc: {
      ru: "Срабатывает, когда **любая сущность или игрок** получает урон (удары по мобам, 3D Geo-боссам, животным, стойкам для брони и игрокам).\n• **Фильтры в заголовке:** `on damage:` — любой урон в мире; `on player damage:` — урон только по игрокам; `on damage of mob:` — урон только по не-игрокам; `on damage of zombie, skeleton:` или `on damage of unionmc_scprp:scp_096:` — фильтр по конкретным ID сущностей; `on damage by player:` — любой удар/выстрел, нанесённый игроком.\n• **Плейсхолдеры:** `%damage%` — величина урона, `%victim%` / `%victim_name%` / `%victim_type%` — жертва, её имя и тип (`player`, `minecraft:zombie`, `ns:boss`), `%attacker%` / `%attacker_name%` / `%attacker_type%` — атакующий (`<none>`, если урон от среды), `%projectile%` — снаряд (`arrow`, `<none>`), `%cause%` — причина (`player`, `mob`, `arrow`, `fall`, `lava`, `inFire`, `onFire`, `drown`, `magic`, `wither`, `explosion`), `%x%`, `%y%`, `%z%`, `%world%`.\n• **Управление и цели:** `cancel event` полностью отменяет удар, `set damage to <число>` меняет итоговый урон на лету, а цели `victim` и `attacker` работают во всех эффектах и выражениях (`health of victim`, `push victim`, `kill victim`). Если жертва не игрок, но атакующий — игрок, `player` в контексте указывает на атакующего игрока.",
      en: "Fires whenever **any entity or player** takes damage (hits on mobs, 3D Geo bosses, animals, armor stands, and players).\n• **Header filters:** `on damage:` — any damage in the world; `on player damage:` — players only; `on damage of mob:` — non-player entities only; `on damage of zombie, skeleton:` or `on damage of unionmc_scprp:scp_096:` — filter by specific entity IDs; `on damage by player:` — any hit or shot dealt by a player.\n• **Placeholders:** `%damage%` — damage amount, `%victim%` / `%victim_name%` / `%victim_type%` — victim ID/nick, display name, and entity type (`player`, `minecraft:zombie`, `ns:boss`), `%attacker%` / `%attacker_name%` / `%attacker_type%` — attacker (`<none>` for environmental damage), `%projectile%` — projectile ID (`arrow`, `<none>`), `%cause%` — damage type (`player`, `mob`, `arrow`, `fall`, `lava`, `inFire`, `onFire`, `drown`, `magic`, `wither`, `explosion`), `%x%`, `%y%`, `%z%`, `%world%`.\n• **Control & targets:** `cancel event` negates the hit, `set damage to <number>` modifies the final damage dynamically, and `victim` / `attacker` work in all entity expressions and effects (`health of victim`, `push victim`, `kill victim`). When a player hits a non-player entity, `player` in context resolves to the attacking player."
    },
    example: {
      ru: `# Отмена урона от падения у игроков в лобби
on player damage:
	if %cause% is "fall":
		if player is in world overworld:
			cancel event

# Индикатор урона и крит x1.5 при ударе игрока по любому мобу или боссу
on damage by player:
	if %victim_type% is not "player":
		set damage to %damage% * 1.5
		send action bar "&eУдар по &f%victim_name%&e: &c-%damage% HP" to player`,
      en: `# Cancel fall damage for players in the lobby world
on player damage:
	if %cause% is "fall":
		if player is in world overworld:
			cancel event

# Damage indicator and 1.5x crit when a player hits any mob or 3D boss
on damage by player:
	if %victim_type% is not "player":
		set damage to %damage% * 1.5
		send action bar "&eHit &f%victim_name%&e: &c-%damage% HP" to player`
    },
    since: "0.2.0", related: ["eff-cancel","eff-stop","cond-gamemode"]
  },
  {
    id: "event-first-join", category: "events",
    name: { ru: "Первый вход", en: "First join" },
    syntax: [
      "on first join:",
      "on firstjoin:"
    ],
    desc: {
      ru: "Игрок ещё ни разу не выходил. Срабатывает вместе с `on join:`, не вместо него.",
      en: "The player has never logged out before. It fires together with `on join:`, not instead of it."
    },
    example: `# Стартовый набор и баланс для новичка
on first join:
	set {coins::%player%} to 100
	give player stone_sword 1
	give player bread 16
	send title "&6Добро пожаловать!" with subtitle "&eВам выдано 100 монет" to player
	broadcast "&aПоприветствуйте нового игрока %player%!"`,
    since: "0.2.0", related: ["event-join","eff-give-item"]
  },
  {
    id: "event-world-change", category: "events",
    name: { ru: "Смена мира", en: "World change" },
    syntax: [
      "on world change:",
      "on change world:",
      "on dimension change:",
      "on worldchange:"
    ],
    desc: {
      ru: "До перехода между измерениями. `%from%` — текущий мир, `%world%` — назначение. `cancel event` запрещает переход.",
      en: "Before dimension travel. `%from%` is the current world and `%world%` the destination. `cancel event` prevents travel."
    },
    example: `# Приветствие при переходе в другой мир
on world change:
	send "&7Переход: &f%from% &7→ &e%world%" to player
	if %world% is "minecraft:the_nether":
		send title "&cНезер" with subtitle "&7Осторожно, здесь жарко!" to player
		give player effect fire_resistance for 10 seconds`,
    since: "0.2.0", related: ["eff-cancel","ph-event","eff-teleport"]
  },
  {
    id: "event-gamemode", category: "events",
    name: { ru: "Смена режима", en: "Game mode change" },
    syntax: [
      "on gamemode change:",
      "on game mode change:",
      "on gamemode:"
    ],
    desc: {
      ru: "Игрок меняет режим. `%from%` — старый, `%gamemode%` — новый (`survival`, `creative`, `adventure`, `spectator`). `cancel event` оставляет старый режим.",
      en: "The player is changing game mode. `%from%` is the old one, `%gamemode%` is the new one (`survival`, `creative`, `adventure`, `spectator`). `cancel event` keeps the old mode."
    },
    example: `# Запрет креатива без прав
on gamemode change:
	if %gamemode% is "creative":
		if player does not have permission "server.creative":
			cancel event
			send "&cНет прав на креатив!" to player
			stop
	send "&eРежим изменён: &7%from% → &a%gamemode%" to player`,
    since: "0.2.0", related: ["eff-cancel","eff-gamemode","cond-gamemode","ph-event"]
  },
  {
    id: "struct-command", category: "structures",
    name: { ru: "Своя команда", en: "Custom command" },
    syntax: [
      "command /<name>:",
      "command /<name> <word> <type>:",
      "command /<name> <type> [type] [<type>]:",
      "permission: <0-4 | LuckPerms node>",
      "permission message: \"<text>\"",
      "cooldown: <N seconds|minutes|hours|ticks|ms>",
      "cooldown message: \"<text with %remaining time%>\"",
      "aliases: <name>, <name>",
      "arguments: <type>, [type]",
      "executable by: players | console | players, console | players and console | both",
      "usage: /<name> <args>",
      "description: <text>",
      "auto tab complete: true | false",
      "trigger:"
    ],
    desc: {
      ru: "Объявляет команду сервера. Слово без скобок — подкоманда (`command /bag take <text>:` → `/bag take <текст>`, `%arg-1%` — текст). `<тип>` — аргумент (можно не передавать, тогда `if arg-1 is not set:` сработает внутри команды!), `[тип]`, `[<тип>]` и `[имя: тип]` — необязательные (включая тип `<timespan>`). Поддерживается как прямой блок действий, так и классический Skript-блок `trigger:` с отступом. Внутри команды можно обращаться к отправителю через `player` **или алиас `sender`** (работает и для игрока, и для консоли в `send \"...\" to sender`!). Заголовки в теле: `permission: <0-4 | узел>`, `permission message: \"&cНет прав!\"`, `cooldown: 20 seconds` (или `minutes`/`hours`/`ticks`/`ms`), `cooldown message: \"&cЖдите %remaining time%!\"`, `aliases: a, b`, `executable by: players | console | players, console | players and console | both`, `usage:`, `description:`, `auto tab complete: true | false`. `/sc reload` пересобирает команды без перезапуска сервера.",
      en: "Declares a server command. A bare word is a subcommand (`command /bag take <text>:` → `/bag take <text>`, `%arg-1%` is the text). `<type>` is a typed argument (if omitted, `if arg-1 is not set:` runs cleanly), while `[type]`, `[<type>]`, and `[name: type]` are optional (including the `<timespan>` type). Both direct action bodies and classic indented Skript `trigger:` blocks are supported. Inside a command, you can target the caller with `player` **or the `sender` alias** (works for both players and the server console in `send \"...\" to sender`!). Header options: `permission: <0-4 | node>`, `permission message: \"&cNo permission!\"`, `cooldown: 20 seconds` (or `minutes`/`hours`/`ticks`/`ms`), `cooldown message: \"&cWait %remaining time%!\"`, `aliases: a, b`, `executable by: players | console | players, console | players and console | both`, `usage:`, `description:`, `auto tab complete: true | false`. `/sc reload` rebuilds commands without restarting."
    },
    example: `# Простая команда со свободным хвостом %args%
command /hello:
	send "&bПривет из %script%, %player%! Ты написал: %args%" to player

# Команда с проверкой, передан ли аргумент
command /abctoggle <text>:
	permission: server.toggle
	if arg-1 is not set:
		send "&eИспользование: /abctoggle <on|off>" to player
		stop
	if arg-1 is not "on" or "off":
		send "&cУкажите on или off!" to player
		stop
	send "&aРежим переключён на: %arg-1%" to player

# Команда с типами, алиасами и ограничением исполнителя
command /heal <player> [integer]:
	permission: 2
	aliases: h, healme
	executable by: players and console
	if arg-2 is set:
		heal arg-1 by arg-2
	else:
		heal arg-1`,
    since: "0.1.0", related: ["cfg-command-override-priority","ph-args","cmd-reload","struct-options","struct-function"]
  },
  {
    id: "struct-function", category: "structures",
    name: { ru: "Функция", en: "Function" },
    syntax: [
      "function <name>(<p1>: <type>, <p2>: <type>, ...):",
      "<name>(<arg1>, <arg2>, <arg3>, ...)"
    ],
    desc: {
      ru: "Объявляет переиспользуемую функцию внутри скрипта. Поддерживается **любое количество параметров** (0, 1, 2, 3 и более — через запятую). Двоеточие в заголовке необязательно, тело пишется с отступом. Все типы параметров и синонимы: `player`, `offline player` (`offline`), `entity`, `block`, `location`, `text` (`string`), `integer` (`int`), `number`, `boolean` (`bool`), `world`, `item`. Вызывается отдельной строкой или из `run MyFunc(...)` в GUI. Аргументами могут быть любые выражения (`player`, `targeted player`, `location of targeted block`, `{переменная}`). Параметр `player` работает как цель (`send \"hi\" to who`, `health of who`, `%who%`). Имя функции нечувствительно к регистру. `stop` завершает только эту функцию.",
      en: "Declares a reusable function inside the script. Supports **any number of parameters** (0, 1, 2, 3 or more, comma-separated). Colon is optional; body is indented. All parameter types & aliases: `player`, `offline player` (`offline`), `entity`, `block`, `location`, `text` (`string`), `integer` (`int`), `number`, `boolean` (`bool`), `world`, `item`. Called on its own line or from GUI `run MyFunc(...)`. Arguments can be any expression. A `player` parameter acts as a target (`send \"hi\" to who`, `health of who`, `%who%`). Case-insensitive name. `stop` exits only this function."
    },
    example: `# Функция с игроком и числом
function GiveReward(who: player, coins: integer, label: text):
	add coins to {coins::%who%}
	send "&a+%coins% монет (%label%)!" to who
	play sound entity.experience_orb.pickup to who

# Функция с локацией и блоком
function Mark(spot: location, id: block):
	set block at spot to id

command /bonus:
	GiveReward(player, 50, "ежедневный бонус")
	Mark(location of targeted block, gold_block)`,
    since: "0.4.4", related: ["eff-send","eff-set-block","expr-targeted-player","expr-targeted-entity","expr-location"]
  },
  {
    id: "struct-options", category: "structures",
    name: { ru: "Заготовки options", en: "Options" },
    syntax: [
      "options:",
      "<name>: <value>",
      "{@<name>}"
    ],
    desc: {
      ru: "Заготовки файла, как в Skript. Имя — буквы, цифры, _ и -. Значение подставляется вместо `{@имя}` до разбора строки, в том числе внутри кавычек и в других заготовках. Неизвестное `{@имя}` — ошибка в журнале.",
      en: "Per-file templates, as in Skript. A name is letters, digits, _ and -. The value replaces `{@name}` before the line is parsed, including inside quotes and inside other options. An unknown `{@name}` is a journal error."
    },
    example: `options:
	prefix: &7[&6Сервер&7]
	currency: монет
	price: 25
	shop_msg: {@prefix} &aКуплено за {@price} {@currency}!

on join:
	send "{@prefix} &fДобро пожаловать, %player%!" to player

command /buy_diamond:
	if {coins::%player%} >= {@price}:
		remove {@price} from {coins::%player%}
		give player diamond 1
		send "{@shop_msg}" to player`,
    since: "0.4.1", related: ["eff-send","struct-command"]
  },
  {
    id: "struct-if", category: "structures",
    name: { ru: "Условие if / else", en: "if / else" },
    syntax: [
      "if <condition>:",
      "else if <condition>:",
      "elif <condition>:",
      "else:"
    ],
    desc: {
      ru: "Выполняет вложенные действия, если условие верно. `else:`, `else if` и `elif` пишутся на том же отступе сразу после блока. Можно также писать несколько независимых `if:` подряд — каждое проверится отдельно. Несколько проверок в одной строке — через `and` и `or` (`and` связывается теснее).",
      en: "Runs the nested actions when the condition is true. `else:`, `else if`, and `elif` go at the same indent right after the block. Consecutive independent `if:` blocks also work sequentially without needing `else if`. Several checks in one line use `and` and `or` (`and` binds tighter)."
    },
    example: `# Цепочка if / else if / else
command /rank:
	if {coins::%player%} >= 1000:
		send "&6Ранг: Легенда" to player
	else if {coins::%player%} >= 200:
		send "&bРанг: Мастер" to player
	else:
		send "&7Ранг: Новичок" to player

# Составное условие с and / or и списком значений
if player is alive and {role::%player%} is "mage" or "archer":
	send "&aКлассовый навык готов!" to player`,
    since: "0.1.0", related: ["struct-every","cond-compare","cond-and","cond-player"]
  },
  {
    id: "struct-every", category: "structures",
    name: { ru: "Таймер every", en: "every timer" },
    syntax: [
      "every <number> seconds:",
      "every <number> minutes:",
      "every <number> ticks:",
      "every second:",
      "every minute:",
      "every tick:"
    ],
    desc: {
      ru: "Повторяет блок по таймеру сервера (`20 ticks = 1 second`). Допустимые единицы: `tick`/`ticks`, `second`/`seconds`, `minute`/`minutes` (от 1 тика до 1 часа). Период задаётся числом в заголовке. Внутри нет `player` — используйте `all players`, `loop all players:` или `broadcast`. `every tick:` выполняется 20 раз в секунду — держите тело максимально лёгким.",
      en: "Repeats a block on the server timer (`20 ticks = 1 second`). Units: `tick`/`ticks`, `second`/`seconds`, `minute`/`minutes` (1 tick to 1 hour). Period is a literal number in the header. No `player` in context — use `all players`, `loop all players:` or `broadcast`. Keep `every tick:` very lightweight."
    },
    example: `# Обновление скорборда каждую секунду
every 1 second:
	loop all players:
		set scoreboard line 1 to "&eМонеты: &f%{coins::%loop-player%}%" for loop-player

# Автообъявление каждые 5 минут
every 5 minutes:
	broadcast "&6[Совет] &fИспользуйте /menu для открытия меню сервера!"

# Быстрый тик мини-игры (каждые 4 тика = 5 раз в секунду)
every 4 ticks:
	loop all players:
		if {-game::%loop-player%} is true:
			TickGame(loop-player)`,
    since: "0.2.0", related: ["struct-wait","struct-loop","expr-property"]
  },
  {
    id: "struct-wait", category: "structures",
    name: { ru: "Пауза wait", en: "wait" },
    syntax: [
      "wait <number> seconds",
      "wait <number> ticks",
      "wait <number> minutes"
    ],
    desc: {
      ru: "Приостанавливает выполнение строк **ниже на том же отступе** на указанное время (без двоеточия). Единицы времени: `tick`/`ticks`, `second`/`seconds`, `minute`/`minutes` (максимум 5 минут). Число может быть `{переменной}` или выражением. Код вне текущего блока не ждёт. Если игрок вышел с сервера во время паузы — остаток не выполнится. `loop-player` после паузы не сохраняется.",
      en: "Pauses lines **below at the same indent** for the given duration (no colon). Units: `tick`/`ticks`, `second`/`seconds`, `minute`/`minutes` (max 5 minutes). Number may be a `{variable}` or expression. Code outside the block does not wait. If the player disconnects during the wait, remaining lines are skipped. `loop-player` is not preserved across `wait`."
    },
    example: `# Обратный отсчёт перед телепортом
command /spawn:
	send "&eТелепорт через 3 секунды..." to player
	wait 1 second
	send action bar "&e2..." to player
	wait 1 second
	send action bar "&e1..." to player
	wait 1 second
	teleport player to world spawn
	send "&aВы на спавне!" to player

# Пауза с переменной в тиках
command /blink:
	fade screen of player to #000000 in 5 stay 10 out 5 ticks
	wait 10 ticks
	teleport player to location of targeted block`,
    since: "0.2.0", related: ["struct-every","eff-send"]
  },
  {
    id: "struct-chance", category: "structures",
    name: { ru: "Шанс", en: "Chance" },
    syntax: ["chance of <number>%:"],
    desc: {
      ru: "Вложенные действия выполняются с шансом 0–100. Знак `%` можно не писать. Число — литерал, `{переменная}` или выражение.",
      en: "The nested actions run with a 0–100 chance. The `%` sign is optional. The number is a literal, a `{variable}` or an expression."
    },
    example: `# Редкий дроп при добыче блока
on break:
	if %block% is "minecraft:stone":
		chance of 15%:
			give player iron_nugget 1
			send action bar "&7Найден самородок железа!" to player

# Шанс из переменной (например, уровень удачи)
on kill:
	chance of {luck_chance::%player%}%:
		give player emerald 1
		send "&aКритический лут: +1 изумруд!" to player`,
    since: "0.2.0", related: ["event-break","expr-random"]
  },
  {
    id: "struct-loop", category: "structures",
    name: { ru: "Цикл", en: "Loop" },
    syntax: [
      "loop all players [in [world] <world>]:",
      "loop all entities|mobs|living entities|items [in [world] <world>]:",
      "loop entities|mobs|items in radius <N> of <center>:",
      "loop [all] blocks in radius <N> of <center> [sphere|cube|hollow]:",
      "loop [all] blocks from <loc1> to <loc2> [in [world] <world>]:",
      "loop <target>'s inventory:   |   loop [all] worlds:   |   loop {<name>::*}:   |   loop <N> times:"
    ],
    desc: {
      ru: "Универсальный цикл по игрокам (`loop-player`), сущностям/мобам/дропам (`loop-entity`, `loop-entity-uuid`), блокам в радиусе или области (`loop-block`, `location of loop-block`, `loop-location`, `loop-x/y/z`), инвентарю (`loop-item`, `loop-slot`), всем загруженным мирам (`loop-world`), спискам `{имя::*}` (`loop-index`, `loop-value`) или числу повторений (`N times`). Все циклы поддерживают `wait` внутри тела и вложенность с нумерацией (`loop-value-1`, `loop-index-1`, `loop-player-1`, `loop-entity-1`, `loop-block-1`, `loop-location-1`, `loop-item-1`, `loop-slot-1`, `loop-world-1`, `loop-number-1`), а также варианты через подчёркивание (`loop_block`, `loop_entity` и т.д.). `loop-block` работает везде: в `set block at location of loop-block to ...`, `set loop-block to ...`, `facing of loop-block`, `set facing of loop-block to ...`, `loop-block's facing/location/x/y/z/world/nbt`, условиях (`if loop-block is stone:`, `if loop-block is powered:`), телепорте, частицах, звуках и свете. `loop-entity` работает в эффектах (`damage`, `heal`, `teleport`, `play sound`, `set nbt`), выражениях (`health/type/facing/nbt of loop-entity`) и условиях (`if loop-entity is alive|burning|a zombie|in world ...:`).",
      en: "Universal loop over players (`loop-player`), entities/mobs/items (`loop-entity`, `loop-entity-uuid`), blocks in a radius or box region (`loop-block`, `location of loop-block`, `loop-location`, `loop-x/y/z`), player inventories (`loop-item`, `loop-slot`), all loaded worlds (`loop-world`), `{list::*}` variables (`loop-index`, `loop-value`), or a count (`N times`). Every loop supports `wait` inside its body, underscore aliases (`loop_block`, `loop_entity`, etc.), and depth-numbered nested references (`loop-value-1`, `loop-index-1`, `loop-player-1`, `loop-entity-1`, `loop-block-1`, `loop-location-1`, `loop-item-1`, `loop-slot-1`, `loop-world-1`, `loop-number-1`). `loop-block` works everywhere: `set block at location of loop-block to ...`, `set loop-block to ...`, `facing of loop-block`, `set facing of loop-block to ...`, `loop-block's facing/location/x/y/z/world/nbt`, conditions (`if loop-block is stone:`, `if loop-block is powered:`), teleports, particles, sounds, and lights. `loop-entity` works in effects (`damage`, `heal`, `teleport`, `play sound`, `set nbt`), expressions (`health/type/facing/nbt of loop-entity`), and conditions (`if loop-entity is alive|burning|a zombie|in world ...:`)."
    },
    example: {
      ru: `# Цикл по всем игрокам онлайн
command /gather:
	permission: 2
	loop all players:
		teleport loop-player to player
		send "&e%loop-player%, вас призвал %player%!" to loop-player

# Цикл по блокам в радиусе: проверка, поворот и замена
command /flipstairs:
	loop blocks in radius 5 of player:
		if loop-block is oak_stairs:
			set {-dir} to facing of loop-block
			set block at location of loop-block to spruce_stairs
			set facing of loop-block to {-dir}

# Цикл по сущностям в радиусе
command /burnmobs:
	loop entities in radius 10 of player:
		if loop-entity is a zombie:
			ignite loop-entity for 5 seconds`,
      en: `# Loop over all online players
command /gather:
	permission: 2
	loop all players:
		teleport loop-player to player
		send "&e%loop-player%, you were summoned by %player%!" to loop-player

# Loop over blocks in radius: check, facing, and replace
command /flipstairs:
	loop blocks in radius 5 of player:
		if loop-block is oak_stairs:
			set {-dir} to facing of loop-block
			set block at location of loop-block to spruce_stairs
			set facing of loop-block to {-dir}

# Loop over entities in radius
command /burnmobs:
	loop entities in radius 10 of player:
		if loop-entity is a zombie:
			ignite loop-entity for 5 seconds`
    },
    since: "0.1.2", related: ["target-loop-player","ph-loop-player","ph-loop-index","expr-variable","target-all"]
  },
  {
    id: "struct-define-block", category: "structures",
    name: { ru: "Свой блок", en: "Custom block" },
    syntax: [
      "define block <id>:",
      "define block <namespace>:<id>:"
    ],
    desc: {
      ru: "Регистрирует кастомный блок (и его предмет-блок) во вкладке ScriptCraft. Все свойства (необязательные):\n• `name:` — отображаемое имя (в кавычках).\n• `hardness:` — твёрдость/время ломания (по умолчанию `1.5`, камень `1.5`, обсидиан `50`).\n• `resistance:` — взрывоустойчивость (по умолчанию `6`).\n• `sound:` — звук шагов/ломания: `stone` (по умолчанию), `wood`, `metal`, `glass`, `grass`, `sand`, `wool`, `gravel`, `honey`, `slime`, `snow`.\n• `light:` — уровень свечения `0`–`15` (по умолчанию `0`).\n• `requires_tool:` — `true` / `false` (нужен ли подходящий инструмент для дропа).\n• `facing:` — поворот при установке: `none` (`false`, `no` — без поворота), `horizontal` (`true`, `yes` — 4 стороны света, как печь), `all` (все 6 сторон, как раздатчик). Модель для поворота должна смотреть на север.\n• `render:` — режим отрисовки: `solid` (`opaque`, `cube` — обычный куб), `cutout` (`transparent`, `cutout_mipped` — прозрачные вырезы, как листва), `translucent` (`glass` — полупрозрачное стекло).\n• `model:` — путь к обычной JSON-модели блока (например `\"minecraft:block/oak_log\"` или `\"mymod:block/pillar\"`) либо к 3D `.geo.json` модели (GeckoLib).\n• `full:` — `true` / `false` (`false` не прячет грани соседних блоков и пола под 3D-моделью; с **v1.4.0** блоки с `full: false`, `render: cutout/translucent` или кастомной JSON-моделью автоматически не перекрывают соседние блоки — даже с Sodium/Embeddium/Rubidium).\n• `block_light:` (**v1.5.6**, улучшено в **v1.5.9**, синонимы `light_block`, `blocks_light`, `block_skylight`, `opaque_light`) — `auto` (по умолчанию), `true`/`sky` (на полных кубах блокирует и небо `15`, и блочный свет `15`; на неполных 3D-моделях, клиньях, ступенях и плитах блокирует **100% дневного/небесного света `15`**, но оставляет блочный свет комнаты `1`, чтобы внутренние и ступенчатые грани не чернели!), `solid`/`all` (жёстко `15/15` даже на неполных моделях), `false` (`0` — пропускает свет) или точное ослабление `0`–`15`. Обычные полнокубные блоки, у которых не указаны ни `full`, ни `block_light`, с **v1.5.9** автоматически ведут себя 1-в-1 как ванильный камень/бетон (динамические `canOcclude` и `isSolidRender`, мягкие угловые AO-тени и защита от `15 sky`), а для уже построенных чанков доступна команда `/sc relight [радиус|all]`. Доступно также в Редакторе блоков Studio.\n• **Оптимизация массового ломания и рендера (v1.5.6):** обычные статичные блоки (без Geo/dynamic/roll/pane) работают без `ScriptBlockEntity`, кэшируют свойства в O(1) и не перегружают глобальный рендер чанков при массовом строительстве и ломании.\n• **Формы, мульти-генерация, авто-хитбоксы, вращение, редстоун и хамелеоны (v1.2.0–1.2.2)**: `shape:` (`cube`, `slab`, `stairs`, `vertical_slab`, `pane`, `slope`), `forms:` (авто-создание полублоков/ступенек/плит/панелей/клиньев из одного `define block`!), `hitbox: \"x1 y1 z1 x2 y2 z2; ...\"` и `auto_hitbox: true` (авто-хитбокс и многоблочная коллизия из `.geo.json` или обычной JSON-модели), `hitbox_on_animate: true|false` (**v1.4.4–1.4.5** — физический хитбокс Geo-блока плавно двигается за костями анимации и поднимает сущностей вверх), `roll: true` (поворот по оси на 90° ПКМ в креативе), `redstone_power: 0..15` (отдача сигнала редстоуна), `dynamic: true` + `dynamic_click:` (динамические блоки-хамелеоны, перенимающие текстуры любого блока по ПКМ или из скрипта).\n• Физика: `friction:` скольжение `0`–`1` (камень `0.6`, лёд `0.98`), `speed:` множитель скорости ходьбы `0`–`8` (песок душ `0.4`), `jump:` множитель прыжка `0`–`2` (мёд `0.5`), `gravity:` `true`/`false` (падает как песок), `collision:` `true`/`false` (`false` — можно проходить насквозь), `flammable:` `true`/`false` или `burn:` и `spread:` (горючесть и распространение огня; доски: `burn: 5`, `spread: 20`; шерсть: `burn: 30`, `spread: 60`).\nДопустимые символы id: `a-z 0-9 _ . -`. Блок, объявленный до старта сервера, получает настоящий id (`mypack:crystal_block`); новый после `/sc reload` живёт во временном слоте `scriptcraft:dyn_block_N` до перезапуска.",
      en: "Registers a custom block (and its block item) in the ScriptCraft creative tab. All properties (optional):\n• `name:` — display name.\n• `hardness:` — break hardness (default `1.5`, obsidian `50`).\n• `resistance:` — blast resistance (default `6`).\n• `sound:` — sound group: `stone` (default), `wood`, `metal`, `glass`, `grass`, `sand`, `wool`, `gravel`, `honey`, `slime`, `snow`.\n• `light:` — light emission `0`–`15` (default `0`).\n• `requires_tool:` — `true` / `false`.\n• `facing:` — placement rotation: `none` (`false`, `no`), `horizontal` (`true`, `yes` — 4 directions), `all` (6 directions). Rotating models must face north.\n• `render:` — render layer: `solid` (`opaque`, `cube`), `cutout` (`transparent`, `cutout_mipped`), `translucent` (`glass`).\n• `model:` — path to a standard JSON block model (e.g. `\"minecraft:block/oak_log\"` or `\"mymod:block/pillar\"`) or a 3D `.geo.json` model (GeckoLib).\n• `full:` — `true` / `false` (`false` avoids culling adjacent floor/wall faces under 3D models; since **v1.4.0**, blocks with `full: false`, `render: cutout/translucent`, or a custom JSON model automatically never occlude neighbor faces — including under Sodium/Embeddium/Rubidium).\n• `block_light:` (**v1.5.6**, upgraded in **v1.5.9**, aliases `light_block`, `blocks_light`, `block_skylight`, `opaque_light`) — `auto` (default), `true`/`sky` (on full cubes blocks both SkyLight `15` and BlockLight `15`; on non-full 3D models, wedges, stairs, and slabs blocks **100% of daylight/skylight `15`** while preserving room BlockLight `1` so internal stepped faces never turn pitch-black!), `solid`/`all` (strict `15/15` blackout even on non-full models), `false` (`0` — lets light pass through), or custom light attenuation `0`–`15`. Plain full-cube blocks that omit both `full` and `block_light` automatically behave 1:1 like vanilla stone/concrete since **v1.5.9** (dynamic `canOcclude` & `isSolidRender`, smooth corner AO shadows, zero `15 sky` leaks), and `/sc relight [radius|all]` recalculates lighting in already-built chunks. Also editable in the Studio Block Editor.\n• **Mass-Break & Rendering Optimization (v1.5.6):** static custom blocks (non-Geo/dynamic/roll/pane) skip `ScriptBlockEntity` allocation, cache metadata in O(1), and avoid global BER/chunk-rebuild spikes during mass block breaking.\n• **Shapes, Multi-Forms, Auto-Hitboxes, Axis Roll, Redstone & Dynamic Chameleons (v1.2.0–1.2.2)**: `shape:` (`cube`, `slab`, `stairs`, `vertical_slab`, `pane`, `slope`), `forms:` (auto-generates slabs/stairs/vertical slabs/panes/slopes from one single `define block`!), `hitbox: \"x1 y1 z1 x2 y2 z2; ...\"` and `auto_hitbox: true` (automatic hitbox & multi-block collision from `.geo.json` or JSON block models), `hitbox_on_animate: true|false` (**v1.4.4–1.4.5** — GeckoLib collision hitbox follows animated bones and smoothly lifts standing entities), `roll: true` (90° creative axis rotation on RMB), `redstone_power: 0..15` (redstone signal output), `dynamic: true` + `dynamic_click:` (chameleon blocks that copy any block's textures on RMB or via script).\n• Physics: `friction:` `0`–`1` (stone `0.6`, ice `0.98`), `speed:` `0`–`8` (soul sand `0.4`), `jump:` `0`–`2` (honey `0.5`), `gravity:` `true`/`false`, `collision:` `true`/`false` (`false` = walk-through), `flammable:` `true`/`false` or `burn:` & `spread:` (planks `5`/`20`, wool `30`/`60`).\nValid id chars: `a-z 0-9 _ . -`. Startup blocks get real ids; blocks added on `/sc reload` use temporary slots `scriptcraft:dyn_block_N` until restart."
    },
    example: `# Твёрдый светящийся блок с поворотом по 4 сторонам
define block crystal_block:
	name: "Кристальный блок"
	hardness: 5
	resistance: 6
	sound: metal
	light: 7
	requires_tool: true
	facing: horizontal
	render: solid
	full: true

# Прозрачный 3D-фонарь с поворотом во все 6 сторон
define block neon_lantern:
	name: "Неоновый фонарь"
	sound: glass
	light: 15
	facing: all
	render: cutout
	full: false

# Неполная 3D-панель бункера с уникальным хитбоксом, но полностью блокирующая дневной свет (v1.5.6)
define block bunker_panel:
	name: "Бункерная панель"
	sound: metal
	model: "mymod:block/bunker_panel"
	hitbox: auto
	render: cutout
	full: false
	block_light: true

# Скользкий лёд и замедляющая грязь
define block super_ice:
	name: "Суперлёд"
	sound: glass
	friction: 0.98
	speed: 1.4

# Сыпучий песок с гравитацией
define block quicksand:
	name: "Зыбучий песок"
	sound: sand
	gravity: true
	collision: false
	speed: 0.35

# Горючий блок (как шерсть)
define block magic_wool:
	name: "Магическая шерсть"
	sound: wool
	burn: 30
	spread: 60`,
    since: "0.1.0", related: ["struct-block-forms-shapes", "prop-hitbox-on-animate", "struct-dynamic-blocks", "struct-define-item", "struct-namespace"]
  },
  {
    id: "struct-define-item", category: "structures",
    name: { ru: "Свой предмет", en: "Custom item" },
    syntax: [
      "define item <id>:",
      "define item <namespace>:<id>:"
    ],
    desc: {
      ru: "Регистрирует кастомный предмет во вкладке ScriptCraft. Все свойства:\n• `name:` — отображаемое имя.\n• `type:` — тип поведения предмета (поддерживаются синонимы):\n  — `item` (`normal`, `basic`) — обычный предмет (по умолчанию).\n  — `food` (`eat`, `edible`) — еда (съедобный предмет).\n  — `drink` (`beverage`, `potion` — v1.2.0) — напиток с анимацией и звуком питья (`always_eat: true` по умолчанию).\n  — `spawn_egg` (`egg` — v1.2.0) — двухцветное яйцо призыва моба (`spawn_entity:`, `egg_colors:`).\n  — `sword` — меч (повышенный урон, режет паутину).\n  — `pickaxe` (`pick`) — кирка (копает камень и руды).\n  — `axe` — топор (рубит дерево, высокий урон).\n  — `shovel` (`spade`) — лопата (копает землю/песок/снег).\n  — `hoe` — мотыга (копает листву/сено/губки).\n  — `fishing_rod` (`fishing`, `rod`) — удочка (закидывает поплавок).\n  — `shears` (`shear`, `scissors`) — ножницы (стрижёт шерсть, листву, ковры, паутину).\n• `rarity:` — редкость и цвет названия: `common` (белый, по умолчанию), `uncommon` (жёлтый), `rare` (голубой), `epic` (фиолетовый).\n• `stack_size:` — максимальный стак `1`–`64` (по умолчанию `64`, для инструментов `1`).\n• `model:` — привязка обычной JSON-модели предмета (например `\"minecraft:item/diamond_sword\"` или `\"mymod:item/staff\"`) либо 3D `.geo.json` модели.\n• `fire_resistant:` — `true` / `false` (не горит в лаве и огне, как незерит).\n• Для еды и напитков (`food`, `drink`): `nutrition:` голод `0`–`20`, `saturation:` насыщение `0`–`2`, `always_eat:` `true`/`false`, а также (v1.2.0) `use_duration:` длительность в тиках, `return_item:` возврат тары (пустой банки/миски/бутылки), `cooldown:` кулдаун в тиках, `heal:` мгновенное лечение HP и `effects:` эффекты зелий (`\"speed 20 1, regeneration 5 0\"`).\n• Зажатие ПКМ (`hold: true`, v1.2.0): ванильные позы (`use_animation: bow|spyglass|spear|block|drink`) и одновременные анимации **GeckoLib** (`hold_geo_animation` + `hold_geo_view: first_person|third_person|all`) и **PlayerAnimator** (`hold_player_animation` + `hold_player_view: third_person|first_person|all`).\n• Для инструментов (`sword`, `pickaxe`, `axe`, `shovel`, `hoe`, `fishing_rod`, `shears`): `tier:` материал `wood` (`wooden`), `stone`, `iron` (по умолчанию), `gold` (`golden`), `diamond`, `netherite`; `durability:` прочность (`0` — не ломается; если не указывать — ванильная: wood `59`, stone `131`, iron `250`, gold `32`, diamond `1561`, netherite `2031`, fishing_rod `64`, shears `238`).",
      en: "Registers a custom item in the ScriptCraft creative tab. All properties:\n• `name:` — display name.\n• `type:` — item behaviour (with aliases):\n  — `item` (`normal`, `basic`) — plain item (default).\n  — `food` (`eat`, `edible`) — edible food.\n  — `drink` (`beverage`, `potion` — v1.2.0) — drinkable item with drinking animation & sound (`always_eat: true` by default).\n  — `spawn_egg` (`egg` — v1.2.0) — two-tone mob spawn egg (`spawn_entity:`, `egg_colors:`).\n  — `sword` — sword.\n  — `pickaxe` (`pick`) — pickaxe.\n  — `axe` — axe.\n  — `shovel` (`spade`) — shovel.\n  — `hoe` — hoe.\n  — `fishing_rod` (`fishing`, `rod`) — fishing rod.\n  — `shears` (`shear`, `scissors`) — shears.\n• `rarity:` — `common` (white, default), `uncommon` (yellow), `rare` (aqua), `epic` (light purple).\n• `stack_size:` — `1`–`64` (default `64`, `1` for tools).\n• `model:` — attach a standard JSON item model (e.g. `\"minecraft:item/diamond_sword\"` or `\"mymod:item/staff\"`) or a 3D `.geo.json` model.\n• `fire_resistant:` — `true` / `false` (survives lava/fire).\n• Food & Drink options (`food`, `drink`): `nutrition:` `0`–`20`, `saturation:` `0`–`2`, `always_eat:` `true`/`false`, plus (v1.2.0) `use_duration:` ticks, `return_item:` empty container item, `cooldown:` ticks, `heal:` instant HP heal, and `effects:` potion buffs (`\"speed 20 1, regeneration 5 0\"`).\n• RMB Hold (`hold: true`, v1.2.0): vanilla poses (`use_animation: bow|spyglass|spear|block|drink`) plus simultaneous **GeckoLib** (`hold_geo_animation` + `hold_geo_view: first_person|third_person|all`) and **PlayerAnimator** (`hold_player_animation` + `hold_player_view: third_person|first_person|all`) animations.\n• Tool options (`sword`, `pickaxe`, `axe`, `shovel`, `hoe`, `fishing_rod`, `shears`): `tier:` `wood` (`wooden`), `stone`, `iron` (default), `gold` (`golden`), `diamond`, `netherite`; `durability:` (`0` = unbreakable; defaults: wood `59`, stone `131`, iron `250`, gold `32`, diamond `1561`, netherite `2031`, fishing_rod `64`, shears `238`)."
    },
    example: `# Обычный предмет (валюта/артефакт)
define item energy_core:
	name: "Энергетическое ядро"
	type: item
	stack_size: 64
	rarity: rare
	fire_resistant: true

# Еда, которую можно есть даже при полном голоде
define item energy_bar:
	name: "Энергетический батончик"
	type: food
	nutrition: 8
	saturation: 0.8
	always_eat: true
	rarity: uncommon

# Инструмент (меч / кирка / топор / лопата / мотыга)
define item plasma_pickaxe:
	name: "Плазменная кирка"
	type: pickaxe
	tier: netherite
	durability: 2500
	rarity: epic
	fire_resistant: true

# Удочка и ножницы
define item pro_rod:
	name: "Золотая удочка"
	type: fishing_rod
	durability: 200

define item crystal_shears:
	name: "Кристальные ножницы"
	type: shears
	durability: 500`,
    since: "0.1.0", related: ["struct-consumables-drinks", "struct-item-hold", "struct-spawn-eggs", "struct-define-block", "eff-give-item"]
  },
  {
    id: "struct-namespace", category: "structures",
    name: { ru: "Свой namespace", en: "Custom namespace" },
    syntax: [
      "namespace <ns>",
      "namespace <ns>:",
      "modid <ns>:"
    ],
    desc: {
      ru: "Строка без отступа: все следующие `define` в этом файле получат id `<ns>:...` (в следующем файле снова `scriptcraft`). Запрещены `minecraft`, `forge`, `neoforge`, `c`; только латиница `a-z 0-9 _ . -`. Ресурсы таких блоков кладутся в `scriptcraft/resources/assets/<ns>/`.",
      en: "A line without indent: every following `define` in this file gets the id `<ns>:...` (the next file starts with `scriptcraft` again). `minecraft`, `forge`, `neoforge`, `c` are not allowed; only `a-z 0-9 _ . -`. Resources for those blocks go to `scriptcraft/resources/assets/<ns>/`."
    },
    example: `namespace rpg

# Автоматически получат префикс rpg:
define item mana_crystal:     # -> rpg:mana_crystal
	name: "Кристалл маны"
	rarity: rare

define block altar_stone:     # -> rpg:altar_stone
	name: "Алтарь"
	hardness: 10

# Явный id в обход namespace
define item custom:key:       # -> custom:key
	name: "Ключ"`,
    since: "0.1.2", related: ["struct-define-block","struct-define-item"]
  },
  {
    id: "struct-comment", category: "structures",
    name: { ru: "Комментарий и отступы", en: "Comments and indentation" },
    syntax: ["# comment"],
    desc: {
      ru: "Строка, начинающаяся с `#`, — комментарий. Блоки верхнего уровня (`on`, `command`, `define`, `every`) пишутся без отступа и заканчиваются двоеточием, действия — с отступом. В примерах отступ — Tab; один Tab равен четырём пробелам, пробелы тоже понимаются. Ошибка в строке не ломает файл: строка пропускается, ошибка видна в логе и при `/sc reload`. Файлы — UTF-8, `*.sc`; файл с именем на `-` выключен. Старые `*.sk` при запуске мода переименовываются в `*.sc`.",
      en: "A line starting with `#` is a comment. Top-level blocks (`on`, `command`, `define`, `every`) have no indent and end with a colon; actions are indented. Examples use Tab; one Tab equals four spaces, and spaces still work. An error in one line does not break the file: the line is skipped and reported in the log and on `/sc reload`. Files are UTF-8 `*.sc`; a file whose name starts with `-` is disabled. Old `*.sk` files are renamed to `*.sc` when the mod starts."
    },
    example: `# Комментарий на всю строку
# Блоки верхнего уровня пишутся без отступа и с двоеточием:
command /demo:
	# Действия внутри блока пишутся с отступом (Tab или 4 пробела)
	if player is op:
		send "&aТы оператор!" to player
	else:
		send "&7Ты обычный игрок" to player`,
    since: "0.1.0", related: ["cmd-disable"]
  },
  {
    id: "eff-set-var", category: "effects",
    name: { ru: "Записать переменную", en: "Set variable" },
    syntax: ["set {<name>} to <value>"],
    desc: {
      ru: "Записывает значение (число, \"текст\", true/false или другую `{переменную}`). Текст с пробелами — в кавычках. `set {a} to {не_заданная}` удаляет `{a}`.",
      en: "Stores a value (number, \"text\", true/false or another `{variable}`). Text with spaces must be quoted. `set {a} to {unset}` deletes `{a}`."
    },
    example: `# Запись чисел, строк, булевых значений и выражений
set {coins::%player%} to 100
set {motd} to "Добро пожаловать на сервер!"
set {vip::%player%} to true
set {home::%player%} to player's location

# Копирование переменной (если справа пусто — переменная удалится)
set {backup::%player%} to {coins::%player%}`,
    since: "0.1.0", related: ["expr-variable","eff-add-var","eff-remove-var","eff-delete-var"]
  },
  {
    id: "eff-add-var", category: "effects",
    name: { ru: "Прибавить к переменной", en: "Add to variable" },
    syntax: [
      "add <value> to {<name>}",
      "add <value> {<name>}",
      "add <value> to {<name>::*}"
    ],
    desc: {
      ru: "Число к числу: незаданная переменная считается 0. Текст дописывается в конец. `{список::*}` — список, не число: элемент кладётся под следующим номером (1, 2, 3…). Слово `to` можно не писать, если сразу после значения стоит переменная. В значение годится текст, `player` (имя), `loop-player`, `targeted block`, `player's tool` и локация.",
      en: "A number added to a number treats an unset variable as 0. Text is appended. `{list::*}` is a list, not a number: the element is stored at the next index (1, 2, 3…). `to` can be left out when the variable comes right after the value. The value may be text, `player` (the name), `loop-player`, `targeted block`, `player's tool` or a location."
    },
    example: `# Прибавление к числу (незаданная переменная считается 0)
add 25 to {coins::%player%}

# Склейка текста
add " [VIP]" to {title::%player%}

# Добавление элемента в конец списка {list::*}
add player's tool to {tools::%player%::*}
add %player% to {queue::*}`,
    since: "0.1.0", related: ["eff-remove-var","eff-set-var","expr-variable"]
  },
  {
    id: "eff-remove-var", category: "effects",
    name: { ru: "Отнять от переменной", en: "Remove from variable" },
    syntax: [
      "remove <value> from {<name>}",
      "remove <value> {<name>}",
      "remove <value> from {<name>::*}"
    ],
    desc: {
      ru: "Из числа вычитает. Из текста вырезает первое вхождение. Из списка `{список::*}` убирает одно равное значение. Слово `from` можно не писать, если сразу после значения стоит переменная.",
      en: "Subtracts from a number. Cuts the first occurrence out of text. Removes one equal value from a list `{list::*}`. `from` can be left out when the variable comes right after the value."
    },
    example: `# Вычитание числа
remove 10 from {coins::%player%}

# Удаление подстроки из текста
remove "[VIP]" from {title::%player%}

# Удаление одного совпавшего значения из списка
remove %player% from {queue::*}`,
    since: "0.1.0", related: ["eff-add-var","eff-set-var","expr-variable"]
  },
  {
    id: "eff-delete-var", category: "effects",
    name: { ru: "Удалить переменную", en: "Delete variable" },
    syntax: [
      "delete {<name>}",
      "clear {<name>}",
      "delete {<name>::*}"
    ],
    desc: {
      ru: "Удаляет переменную (после этого `is not set`). `delete {list::*}` удаляет все прямые индексы, сам список отдельно не хранится.",
      en: "Deletes a variable (it becomes `is not set`). `delete {list::*}` removes every direct index; the list is not stored on its own."
    },
    example: `# Удалить одну переменную (после этого is not set)
delete {coins::%player%}
clear {-session::%player%}

# Очистить весь список / все подключи
delete {bag::%player%::*}`,
    since: "0.1.0", related: ["eff-set-var","cond-var-set"]
  },
  {
    id: "eff-nbt", category: "nbt",
    name: { ru: "Записать NBT", en: "Set NBT" },
    syntax: [
      "set nbt \"<path>\" of <entity|player|{variable}> to <value>",
      "set nbt \"<path>\" of targeted entity [of <player>] to <value>",
      "set nbt \"<path>\" of targeted block [of <player>] to <value>"
    ],
    desc: {
      ru: "Пишет NBT-тег сущности, игрока, переменной (имя/UUID) или блока в прицеле. Путь как в `/data`: `CustomName`, `Items[0].id`. Число пишется числом, `true`/`false` — байтом, текст — строкой, `{...}` и `[...]` — как SNBT. У блока без данных будет ошибка. Весь тег целиком: `%nbt of targeted entity%`, один путь: `%nbt CustomName of targeted entity%`.",
      en: "Writes an NBT tag on an entity, player, variable (name/UUID) or targeted block. Path matches `/data`: `CustomName`, `Items[0].id`. Numbers are stored as numbers, `true`/`false` as bytes, text as strings, `{...}` and `[...]` as SNBT."
    },
    example: `# Переименовать моба в прицеле и сделать его бессмертным
set nbt "CustomName" of targeted entity to ""&6Страж""
set nbt "Invulnerable" of targeted entity to true
set nbt "NoAI" of targeted entity to true
set nbt "CustomName" of last spawned entity to ""&bБосс""

# Прочитать весь NBT или отдельный тег
send "%nbt of targeted entity%" to player
send "%nbt CustomName of targeted entity%" to player`,
    since: "0.3.9", related: ["eff-nbt-remove","ph-targeted","target-targeted","expr-item-nbt"]
  },
  {
    id: "eff-nbt-remove", category: "nbt",
    name: { ru: "Стереть NBT", en: "Remove NBT" },
    syntax: [
      "remove nbt \"<path>\" of <entity|player|{variable}>",
      "remove nbt \"<path>\" of targeted entity [of <player>]",
      "remove nbt \"<path>\" of targeted block [of <player>]"
    ],
    desc: {
      ru: "Стирает один NBT-путь у сущности, игрока, переменной или блока в прицеле. Путь как в `/data`: `CustomName`, `Items[0].id`. У блока без данных будет ошибка.",
      en: "Removes one NBT path from an entity, player, variable or targeted block. The path is the same as `/data`: `CustomName`, `Items[0].id`."
    },
    example: `# Снять кастомное имя или тег с сущности / блока в прицеле
remove nbt "CustomName" of targeted entity
remove nbt "Lock" of targeted block`,
    since: "0.3.9", related: ["eff-nbt","ph-targeted","target-targeted"]
  },
  {
    id: "eff-send", category: "effects",
    name: { ru: "Сообщение игрокам", en: "Send message" },
    syntax: [
      "send \"<text>\"",
      "send \"<text>\" to <target>",
      "message \"<text>\" to <target>"
    ],
    desc: {
      ru: "Личное сообщение игрокам цели (без `to` — игроку из контекста). Поддерживает плейсхолдеры, `{переменные}`, `{@заготовку}` и цвета `&`. Кавычка внутри текста пишется дважды: `send \"оружие \"\"karabin\"\" старое\" to player`. Плейсхолдеры считаются от вызвавшего, а не от получателя.",
      en: "Private message to the target players (without `to` — the context player). Supports placeholders, `{variables}`, `{@option}` and `&` colours. A quote inside the text is written twice: `send \"weapon \"\"karabin\"\" is old\" to player`. Placeholders are evaluated for the caller, not the recipient."
    },
    example: `# Личное сообщение с цветами, переменными и плейсхолдерами
send "&aПривет, %player%! &7У тебя &e%{coins::%player%}% &7монет" to player

# Кавычки внутри строки (пишутся дважды)
send "&7Оружие ""АК-47"" экипировано" to player

# Отправка группе игроков
send "&eСбор на арене через 10 секунд!" to all players
send "&cРядом враг!" to other players in radius 20 of player`,
    since: "0.1.0", related: ["eff-broadcast","eff-reply","expr-colors"]
  },
  {
    id: "eff-broadcast", category: "effects",
    name: { ru: "Сообщение всем", en: "Broadcast" },
    syntax: ["broadcast \"<text>\""],
    desc: {
      ru: "Сообщение в чат всем игрокам сервера.",
      en: "A chat message to every player on the server."
    },
    example: `# Объявление всем игрокам на сервере
broadcast "&6[Сервер] &fПерезапуск через 5 минут!"
broadcast "&a%player% &7выиграл турнир и получил &e500 монет&7!"`,
    since: "0.1.0", related: ["eff-send"]
  },
  {
    id: "eff-reply", category: "effects",
    name: { ru: "Ответ вызвавшему", en: "Reply" },
    syntax: ["reply \"<text>\""],
    desc: {
      ru: "Ответ тому, кто запустил команду — работает и из консоли (где `player` нет).",
      en: "Replies to whoever ran the command — works from the console too (where there is no `player`)."
    },
    example: `# Работает и для игрока, и для консоли сервера
command /status:
	reply "&aСервер работает! Онлайн: %online%"

command /addcoins <text> <integer>:
	permission: 2
	executable by: players and console
	add arg-2 to {coins::%arg-1%}
	reply "Игроку %arg-1% начислено %arg-2% монет"`,
    since: "0.1.0", related: ["eff-send"]
  },
  {
    id: "eff-title", category: "effects",
    name: { ru: "Титры", en: "Title" },
    syntax: [
      "send title \"<text>\" to <target>",
      "send title \"<text>\" with subtitle \"<text>\" to <target>"
    ],
    desc: {
      ru: "Большой текст по центру экрана (0.5 с появление, 3.5 с показ, 1 с исчезновение).",
      en: "Big text in the middle of the screen (0.5 s fade in, 3.5 s stay, 1 s fade out)."
    },
    example: `# Заголовок и подзаголовок по центру экрана
send title "&6&lПОБЕДА!" with subtitle "&eВы прошли испытание" to player

# Только заголовок всем игрокам
send title "&cБОСС ПОЯВИЛСЯ" to all players`,
    since: "0.1.2", related: ["eff-actionbar","eff-send"]
  },
  {
    id: "eff-actionbar", category: "effects",
    name: { ru: "Строка над хотбаром", en: "Action bar" },
    syntax: [
      "send action bar \"<text>\" to <target>",
      "send actionbar \"<text>\" to <target>"
    ],
    desc: {
      ru: "Короткий текст над панелью быстрого доступа.",
      en: "Short text above the hotbar."
    },
    example: `# Короткий статус над хотбаром
send action bar "&a✔ Точка дома сохранена!" to player
send actionbar "&c❤ %health%/%max_health%  &7|  &e⚡ %food%/20" to all players`,
    since: "0.1.2", related: ["eff-title"]
  },
  {
    id: "eff-sound", category: "effects",
    name: { ru: "Звук (play sound)", en: "Play sound" },
    syntax: [
      "play sound <sound_id> to <target> [with volume <V> [pitch <P>] [min volume <M>]]",
      "play sound <sound_id> at <x y z|location|target> [for <listeners>] [with volume <V> [pitch <P>] [min volume <M>]]",
      "play sound <sound_id> following|from|attached to <player|entity> [for <listeners>] [with volume <V> [pitch <P>] [min volume <M>]]"
    ],
    desc: {
      ru: "Проигрывает ванильные (`entity.player.levelup`, `ui.button.click`), модовые и кастомные `.ogg` звуки из `scriptcraft/resources/assets/<ns>/sounds.json`.\n• `to <target>` — лично указанным игрокам (непозиционный).\n• `at <точка|x y z|игрок|энтити>` — позиционный звук в точке с **плавным затуханием по дистанции** (работает одинаково плавно для mono и stereo `.ogg`). Радиус слышимости = `max(16, volume * 16)` блоков.\n• `following` / `from` / `attached to <игрок|энтити>` (или `at <цель> following`) — **динамическая привязка к движущемуся игроку или энтити**: звук перемещается вместе с ним при ходьбе.\n• `min volume <0..1>` (алиас `minimal volume`) — минимальная громкость на дистанции (звук плавно затухает до этого порога и слышен даже за пределами радиуса).\n• `volume` (`0`–`16`, по умолчанию `1`), `pitch` (`0.5`–`2`, по умолчанию `1`).",
      en: "Plays vanilla (`entity.player.levelup`, `ui.button.click`), modded, and custom `.ogg` sounds from `scriptcraft/resources/assets/<ns>/sounds.json`.\n• `to <target>` — private non-positional sound to target players.\n• `at <location|x y z|target|entity>` — positional sound with **smooth distance attenuation** (works smoothly for both mono and stereo `.ogg`). Audible radius = `max(16, volume * 16)` blocks.\n• `following` / `from` / `attached to <player|entity>` (or `at <target> following`) — **dynamic entity tracking**: the sound source follows the player or entity as they move.\n• `min volume <0..1>` (alias `minimal volume`) — minimum volume floor at distance (fades smoothly down to this floor and remains audible past the radius).\n• `volume` (`0`–`16`, default `1`), `pitch` (`0.5`–`2`, default `1`)."
    },
    example: `# Личный звук игроку
play sound entity.player.levelup to player with volume 0.8 pitch 1.2

# Звук в точке с плавным затуханием (радиус 32 блока) и минимальной громкостью 0.1
play sound entity.generic.explode at location of targeted block with volume 2.0 pitch 0.9 min volume 0.1

# Музыка, привязанная к движущемуся игроку (следует за ним при ходьбе)
play sound mypack:boombox_track following player with volume 2.5 pitch 1.0

# Звук, привязанный к мобу/энтити только для выбранных слушателей
play sound mypack:boss_theme following event-entity for all players with volume 3.0 min volume 0.05`,
    since: "0.1.2", related: ["eff-stop-sound", "eff-title"]
  },
  {
    id: "eff-join-quit-message", category: "effects",
    name: { ru: "Сообщение входа и выхода", en: "Join & quit message" },
    syntax: [
      "set join message to \"<text>\"",
      "set join message to \"\" | none",
      "set quit|leave message to \"<text>\"",
      "set quit|leave message to \"\" | none"
    ],
    desc: {
      ru: "Заменяет стандартное ванильное сообщение о входе (`on join:` / `on first join:`) или выходе (`on quit:`) игрока. Работает как на чистом Forge, так и на гибридных ядрах вроде Mohist/Bukkit. Поддерживает цветовые коды `&` / `#HEX` и плейсхолдеры (`%player%`). Если передать пустую строку `\"\"` или `none`, сообщение полностью скрывается и в чат ничего не отправляется.",
      en: "Replaces the standard player join (`on join:` / `on first join:`) or quit (`on quit:`) broadcast message. Compatible with both pure Forge and hybrid Forge+Bukkit servers such as Mohist. Supports `&` / `#HEX` color codes and placeholders (`%player%`). Passing an empty string `\"\"` or `none` completely suppresses the message so nothing is sent."
    },
    example: `on join:
\tset join message to "&a[+] &f%player% &7зашёл на сервер"

on quit:
\t# Пустая строка полностью отключает сообщение выхода
\tset quit message to ""`,
    since: "1.2.9", related: ["event-join", "event-quit", "eff-broadcast"]
  },
  {
    id: "eff-colored-light", category: "effects",
    name: { ru: "Цветное RGB-освещение (встроенное)", en: "Colored RGB lighting (built-in)" },
    syntax: [
      "spawn|create [colored] light <id> at <x y z|location|target> [with] color <#HEX> [radius <1..20>] [intensity <0.1..2.0>]",
      "spawn|create [colored] light <id> in front of|behind <target> [distance <N>] [with] color <#HEX> [radius <1..20>] [intensity <0.1..2.0>]",
      "spawn|create [colored] light <id> following|from|attached to <player|entity> [with] color <#HEX> [radius <1..20>] [intensity <0.1..2.0>]",
      "set [colored] light <id> color|radius|intensity [to] <value>",
      "move [colored] light <id> to <x y z|location|target>",
      "remove|delete|clear [colored] light <id>",
      "clear|remove all [colored] lights",
      "define block <id>: ... light_color: #RRGGBB, light_radius: <1..20>, light_intensity: <0.1..2.0>",
      "define item <id>: ... light_color: #RRGGBB, light_radius: <1..20>, light_intensity: <0.1..2.0>"
    ],
    desc: {
      ru: "Встроенный воксельный движок **цветного RGB-освещения** (работает из коробки без сторонних модов и шейдеров). В **v1.3.2** усилена геометрия теней и добавлено освещение 3D-моделей:\n• **Строгая окклюзия без просветов сквозь стены (v1.3.2)**: 3D BFS + воксельный DDA-трассировщик прямой видимости + проверка нормалей граней (обратные стороны стен не засвечиваются, а угловые вершины не протекают через глухие блоки).\n• **Освещение 3D-моделей (v1.3.2)**: цветной свет теперь мягко подсвечивает игроков, скины, руку от 1-го лица, мобов, 3D Geo-сущности, предметы в руках и на земле, а также 3D Geo-блоки и BlockEntity!\n• **Скриптовые источники**: статичные (`at <локация>`, `in front of <цель> [distance N]`) и динамические (`following <игрок|энтити>`).\n• **`define block` / `define item` (обычные и 3D Geo)**: свойства `light_color: #HEX`, `light_radius: 1..20`, `light_intensity: 0.1..2.0`.",
      en: "Built-in voxel-occluded **RGB colored lighting** engine (works out of the box with zero external mods or shaders). Upgraded in **v1.3.2** with strict wall occlusion and 3D model illumination:\n• **Zero Wall Bleed (v1.3.2)**: combines 3D BFS propagation with voxel DDA line-of-sight and face-normal incidence checks so solid walls never bleed light onto backfaces or adjacent corners.\n• **3D Model Illumination (v1.3.2)**: colored light smoothly tints and illuminates players, skins, first-person hands, mobs, 3D Geo entities, held and dropped items, as well as 3D Geo blocks and BlockEntities!\n• **Scripted lights**: static (`at <location>`, `in front of <target> [distance N]`) and entity-tracking (`following <player|entity>`).\n• **`define block` / `define item` (regular & 3D Geo)**: add `light_color: #HEX`, `light_radius: 1..20`, `light_intensity: 0.1..2.0`."
    },
    example: `# 1. Статичный красный аварийный свет в комнате (не проходит сквозь стены)
spawn colored light alarm_1 at location of targeted block color #FF2233 radius 12 intensity 1.2

# 2. Динамический неоновый свет, следующий за игроком или мобом
spawn colored light aura_%player% following player color #00E5FF radius 10 intensity 1.0
wait 5 seconds
set colored light aura_%player% color to #BB44FF
wait 3 seconds
remove colored light aura_%player%

# 3. Обычный кастомный блок с цветным светом
define block mypack:neon_lamp:
\tname: "&bНеоновая лампа"
\tlight: 12
\tlight_color: #00E5FF
\tlight_radius: 14
\tlight_intensity: 1.1

# 4. 3D Geo-блок (светильник/сирена) с цветным светом
define block mypack:siren_lamp:
\tname: "&cСирена"
\tmodel: geo/siren.geo.json
\ttexture: textures/siren.png
\tlight_color: #FF1E38
\tlight_radius: 12
\tlight_intensity: 1.3

# 5. Обычный и 3D Geo-предмет с динамическим цветным светом в руке и на земле
define item mypack:plasma_torch:
\tname: "&dПлазменный факел"
\tlight_color: #D946EF
\tlight_radius: 11
\tlight_intensity: 1.0

define item mypack:laser_saber:
\tname: "&aСветовой меч"
\tmodel: geo/saber.geo.json
\ttexture: textures/saber.png
\tlight_color: #22FF66
\tlight_radius: 9
\tlight_intensity: 1.15`,
    since: "1.3.0", related: ["struct-define-block", "struct-define-item", "eff-particle"]
  },
  {
    id: "eff-give-item", category: "effects",
    name: { ru: "Выдать предмет", en: "Give item" },
    syntax: [
      "give <target> <item> [<amount>]",
      "give <target> <amount> <item> [named|with name \"...\"] [with lore \"...\"] [with nbt {...}]",
      "give <target> <item>{<nbt>} [<amount>]",
      "give <target> player's tool",
      "give <target> {<variable>}"
    ],
    desc: {
      ru: "Выдаёт предмет (если инвентарь полон — бросает рядом). В качестве цели можно использовать игрока, `loop-player`, `targeted player [of loop-player]` или `{переменную}` (`give {test::%loop-player%} stick 1`). Поддерживаются глобальные модификаторы предметов: `named \"...\"` / `with name \"...\"`, `with lore \"...\"` (несколько строк через `%nl%` или запятую) и `with nbt {...}` (либо SNBT прямо в id `diamond_sword{Unbreakable:1b}`). Те же модификаторы работают в `set slot` и `drop`.",
      en: "Gives an item (drops nearby if full). Target may be a player, `loop-player`, `targeted player [of loop-player]`, or `{variable}`. Supports global item modifiers: `named \"...\"` / `with name \"...\"`, `with lore \"...\"`, and `with nbt {...}` (or inline SNBT `diamond_sword{Unbreakable:1b}`). Same modifiers work in `set slot` and `drop`."
    },
    example: `# Обычные, кастомные и именованные предметы с описанием и NBT
give player diamond 5
give {test::%loop-player%} minecraft:stick 1 named "&bПосох" with lore "&7Магический жезл", "&eУр. 1" with nbt {Unbreakable:1b}
give all players 1 diamond_sword with name "&6Клинок" with lore "&c+10 урона"

# Предмет с NBT (например, из мода)
give player tacz:modern_kinetic_gun{GunId:"tacz:glock_17"} 1`,
    since: "0.1.0", related: ["struct-define-item","eff-give-effect","eff-set-slot"]
  },
  {
    id: "eff-set-slot", category: "effects",
    name: { ru: "Слот инвентаря", en: "Inventory slot" },
    syntax: [
      "set slot <slot> of <target|'s inventory> to [<amount>] <item> [named|with name \"...\"] [with lore \"...\"] [with nbt {...}]",
      "set slot hotbar <1-9> of <target> to <item>",
      "clear slot <slot> of <target>"
    ],
    desc: {
      ru: "Кладёт один стак в слот. Поддерживает любую цель, включая `{переменную}` и `{test::%player%}'s inventory`. Номера 0–8 — хотбар, 9–35 — инвентарь, 36 ботинки, 37 штаны, 38 нагрудник, 39 шлем, 40 левая рука. Доступны `named` / `with name`, `with lore` и `with nbt {тег}`.",
      en: "Puts one stack into a slot. Supports any target including `{variable}` and `{test::%player%}'s inventory`. Indices 0–8 hotbar, 9–35 storage, 36–39 armor, 40 offhand. Supports `named` / `with name`, `with lore`, and `with nbt {tag}`."
    },
    example: `# Заполнение хотбара, брони и инвентаря по переменной
set slot hotbar 1 of player to 1 diamond_sword{Unbreakable:1b} named "&bМеч героя" with lore "&7Легендарный клинок"
set slot 0 of {test::%player%}'s inventory to 1 stick with name "&aКлюч" with nbt {Custom:1b}
set slot helmet of player to 1 netherite_helmet named "&5Корона"

# Очистить конкретный слот
clear slot 40 of player
clear slot hotbar 9 of {test::%player%}'s inventory`,
    since: "0.4.5", related: ["eff-give-item","expr-item-nbt","eff-nbt"]
  },
  {
    id: "eff-teleport", category: "effects",
    name: { ru: "Телепорт и поворот взгляда", en: "Teleport & Facing" },
    syntax: [
      "teleport <target> to <x> <y> <z> [facing <target|location|north|south|east|west>] [keep_body]",
      "teleport <target> to <target> [facing <target|location>] [keep_body]",
      "teleport <target> to <location> [facing <target|location>] [keep_body]",
      "teleport <target> in front of|behind <target> [distance <N>] [facing <target|location>] [keep_body]",
      "teleport <target> to spawn | world spawn",
      "make <target|entity> face|look at <target|location>",
      "rotate <target|entity> towards|facing <target|location>"
    ],
    desc: {
      ru: "Телепорт по координатам, к другой цели, в локацию, **перед/позади цели (`in front of` / `behind <цель> [distance N]`)** или с мгновенным разворотом камеры (**`facing <цель|локация>`**). В **v1.5.8** при телепорте к локации с `yaw`/`pitch` и при `facing` тело игрока (`yBodyRot`) автоматически выравнивается по взгляду — больше нет ванильного перекрученного торса, ломающего анимации (при желании добавьте `keep_body`, чтобы оставить ванильное поведение; для тонкого управления углами см. `eff-rotation-body`). Также поддерживаются команды `make <сущность> face|look at <цель|локация>` и `rotate <сущность> towards|facing <цель|локация>`.",
      en: "Teleports to coordinates, another target, a location, **in front of / behind a target (`in front of` / `behind <target> [distance N]`)**, or with instant camera orientation (**`facing <target|location>`**). Since **v1.5.8**, teleporting to a location with `yaw`/`pitch` or using `facing` automatically aligns the player's body (`yBodyRot`) to match look yaw, eliminating vanilla torso twist that broke player animations (append `keep_body` to preserve vanilla behavior; see `eff-rotation-body` for full rotation & body lock controls). Also supports `make <entity> face|look at <target|location>` and `rotate <entity> towards|facing <target|location>`."
    },
    example: {
      ru: `# По координатам и локациям
teleport player to 0, 100, 0
teleport player to location(8.5, 64, -12.5, world "lobby", 180, 0)

# Телепорт сущности перед игроком лицом к нему (в одну строку)
teleport targeted entity in front of player distance 2 facing player

# В две строки: телепорт + отдельный поворот взгляда
teleport last spawned entity in front of player distance 2
make last spawned entity look at player
rotate player towards location of targeted block

# Точное смещение (вбок, вверх, вперёд) по взгляду игрока с разворотом к нему
teleport last spawned entity to location of player ^^^vector(0, 0, 2.5) facing player`,
      en: `# By coordinates and locations
teleport player to 0, 100, 0
teleport player to location(8.5, 64, -12.5, world "lobby", 180, 0)

# Teleport an entity in front of a player facing them (one-liner)
teleport targeted entity in front of player distance 2 facing player

# Two-step: teleport + standalone gaze rotation
teleport last spawned entity in front of player distance 2
make last spawned entity look at player
rotate player towards location of targeted block

# Exact view-relative offset (side, up, forward) facing the player
teleport last spawned entity to location of player ^^^vector(0, 0, 2.5) facing player`
    },
    since: "0.1.0", related: ["target-radius","expr-location","screen-world-3d"]
  },
  {
    id: "eff-open-screen", category: "effects",
    name: { ru: "Открыть экран", en: "Open screen" },
    syntax: [
      "open screen \"<title>\" [no dim | dim false] [enter_anim <anim>] [idle_anim <anim>] [exit_anim <anim>] [anim_in <ms>] [anim_out <ms>] [anim_amp <n>] [anim_ease <ease>]:",
      "open screen \"<title>\" to <target> [no dim | dim false] [enter_anim <anim>] [idle_anim <anim>] [exit_anim <anim>]:"
    ],
    desc: {
      ru: "Открывает игрокам кастомный экран (GUI) с перечисленными ниже элементами: `text`, `button`, `slot`, `image`, `bar`, `hotbar`, `list`, `input`, `slider`, `toggle`, `player`, `entity`. По умолчанию позади меню включено стандартное затемнение экрана (`dim true`); добавьте `no dim` (`dim false` или `no background`), чтобы отключить затемнение. В заголовке `open screen`, `create hud` и `create world screen` также поддерживаются **общие анимации всего экрана целиком**: `enter_anim` (`pop`, `fade`, `slide_up/down/left/right`, `zoom_in`, `bounce_in`, `flip_in`, `rotate_in`, `expand_x/y`), `idle_anim` (`float`, `pulse`, `breathe`, `sway`, `shimmer`, `glow`, `spin`, `jitter`), `exit_anim` (`fade_out`, `shrink`, `fly_up/down/left/right`, `zoom_out`, `rotate_out`, `collapse`) + `anim_in`, `anim_out`, `anim_amp`, `anim_ease` — их можно настраивать с живым предпросмотром прямо в визуальном GUI-редакторе Studio!",
      en: "Opens a custom GUI screen with indented elements: `text`, `button`, `slot`, `image`, `bar`, `hotbar`, `list`, `input`, `slider`, `toggle`, `player`, `entity`. Screen background darkening behind the GUI is enabled by default (`dim true`); add `no dim` (`dim false` or `no background`) to disable darkening. The header of `open screen`, `create hud`, and `create world screen` also supports **whole-screen animations**: `enter_anim` (`pop`, `fade`, `slide_up/down/left/right`, `zoom_in`, `bounce_in`, `flip_in`, `rotate_in`, `expand_x/y`), `idle_anim` (`float`, `pulse`, `breathe`, `sway`, `shimmer`, `glow`, `spin`, `jitter`), `exit_anim` (`fade_out`, `shrink`, `fly_up/down/left/right`, `zoom_out`, `rotate_out`, `collapse`) + `anim_in`, `anim_out`, `anim_amp`, `anim_ease` — all configurable with live preview inside the Studio GUI/HUD Editor!"
    },
    example: `command /menu:
	open screen "Главное меню" to player:
		text "&6Привет, %player%!" at 0, -55 color #FFD700 shadow
		slot diamond 1 at 0, -28 tooltip "&bВаш баланс: %{coins::%player%}%"
		button "&aСпавн" at 0, 4 size 120x20 run "/spawn"
		button "&cЗакрыть" at 0, 30 size 120x20 close`,
    since: "0.1.0", related: ["screen-text","screen-button","screen-slot","screen-image","hud-bar","hud-layer"]
  },
  {
    id: "eff-heal", category: "effects",
    name: { ru: "Вылечить", en: "Heal" },
    syntax: [
      "heal <target>",
      "heal <target> by <number>"
    ],
    desc: {
      ru: "Полностью восстанавливает здоровье или добавляет указанное количество (4 = два сердца).",
      en: "Fully restores health or adds the given amount (4 = two hearts)."
    },
    example: `# Полное лечение
heal player

# Лечение на заданное число единиц (4 = 2 сердца)
heal player by 6
heal players in radius 10 of player by {heal_power}`,
    since: "0.1.0", related: ["eff-set-health","eff-damage","eff-feed"]
  },
  {
    id: "eff-damage", category: "effects",
    name: { ru: "Урон", en: "Damage" },
    syntax: ["damage <target> by <number>"],
    desc: {
      ru: "Обычный урон: учитывает броню и режим игры (в креативе не действует).",
      en: "Generic damage: armour and game mode apply (no effect in creative)."
    },
    example: `# Нанести 4 единицы урона (2 сердца, с учётом брони)
damage player by 4
damage other players in radius 5 of player by 6`,
    since: "0.1.2", related: ["eff-heal","eff-kill"]
  },
  {
    id: "eff-set-health", category: "effects",
    name: { ru: "Задать здоровье", en: "Set health" },
    syntax: [
      "set health of <target> to <number>",
      "set player's health to <number>"
    ],
    desc: {
      ru: "Ставит здоровье (от 0 до максимума игрока).",
      en: "Sets health (0 to the player's maximum)."
    },
    example: `# Установить точное здоровье (20 = 10 полных сердец)
set health of player to 20
set player's health to 6`,
    since: "0.1.2", related: ["eff-heal"]
  },
  {
    id: "eff-feed", category: "effects",
    name: { ru: "Накормить", en: "Feed" },
    syntax: [
      "feed <target>",
      "feed <target> by <number>"
    ],
    desc: {
      ru: "Без числа — голод и насыщение на максимум (20); с числом — прибавляет голод.",
      en: "Without a number — food and saturation to max (20); with a number — adds food."
    },
    example: `# Полностью восстановить голод и насыщение
feed player

# Прибавить 6 единиц голода (3 ножки)
feed all players by 6`,
    since: "0.1.2", related: ["eff-set-food","eff-set-saturation"]
  },
  {
    id: "eff-set-food", category: "effects",
    name: { ru: "Голод", en: "Food level" },
    syntax: [
      "set food level of <target> to <number>",
      "set hunger of <target> to <number>",
      "set player's food level to <number>",
      "set player's hunger to <number>"
    ],
    desc: {
      ru: "Ставит голод, 0–20. `hunger` — то же, что `food level`.",
      en: "Sets food level, 0–20. `hunger` is the same as `food level`."
    },
    example: `# Задать уровень голода от 0 до 20
set food level of player to 20
set player's hunger to 6`,
    since: "0.1.2", related: ["eff-set-saturation","eff-feed"]
  },
  {
    id: "eff-set-saturation", category: "effects",
    name: { ru: "Насыщение", en: "Saturation" },
    syntax: [
      "set saturation of <target> to <number>",
      "set player's saturation to <number>"
    ],
    desc: {
      ru: "Ставит насыщение. Оно не бывает больше текущего голода — так устроена ванилла.",
      en: "Sets saturation. It cannot exceed the current food level: that is how vanilla works."
    },
    example: `# Задать насыщение (не может превышать текущий голод)
set food level of player to 20
set saturation of player to 10`,
    since: "0.1.2", related: ["eff-set-food","eff-feed"]
  },
  {
    id: "eff-kill", category: "effects",
    name: { ru: "Убить", en: "Kill" },
    syntax: ["kill <target>"],
    desc: {
      ru: "Убивает игроков цели.",
      en: "Kills the target players."
    },
    example: `# Мгновенно убить цель
kill targeted player
kill players in radius 5 of player`,
    since: "0.1.2", related: ["eff-damage"]
  },
  {
    id: "eff-ignite", category: "effects",
    name: { ru: "Поджечь", en: "Ignite" },
    syntax: ["ignite <target> for <number> seconds"],
    desc: {
      ru: "Поджигает игроков цели на N секунд (1–3600).",
      en: "Sets the target players on fire for N seconds (1–3600)."
    },
    example: `# Поджечь игрока на 5 секунд (допустимо 1–3600)
ignite player for 5 seconds
ignite targeted player for 10 seconds`,
    since: "0.1.2", related: ["eff-extinguish","eff-damage"]
  },
  {
    id: "eff-extinguish", category: "effects",
    name: { ru: "Потушить", en: "Extinguish" },
    syntax: ["extinguish <target>"],
    desc: {
      ru: "Тушит игроков цели.",
      en: "Puts out the fire on the target players."
    },
    example: `# Потушить огонь на игроке
extinguish player
extinguish all players`,
    since: "0.1.2", related: ["eff-ignite","eff-damage"]
  },
  {
    id: "eff-clear-inventory", category: "effects",
    name: { ru: "Очистить инвентарь", en: "Clear inventory" },
    syntax: [
      "clear inventory of <target>",
      "clear player's inventory"
    ],
    desc: {
      ru: "Удаляет все предметы из инвентаря.",
      en: "Removes every item from the inventory."
    },
    example: `# Полностью очистить инвентарь перед мини-игрой
clear inventory of player
clear player's inventory`,
    since: "0.1.2", related: ["eff-give-item"]
  },
  {
    id: "eff-gamemode", category: "effects",
    name: { ru: "Режим игры", en: "Game mode" },
    syntax: [
      "set gamemode of <target> to <mode>",
      "set game mode of <target> to <mode>",
      "set player's gamemode to <mode>"
    ],
    desc: {
      ru: "Меняет игровой режим цели. Все допустимые варианты и сокращения:\n• `survival` / `s` / `0` — выживание\n• `creative` / `c` / `1` — творческий\n• `adventure` / `a` / `2` — приключение\n• `spectator` / `sp` / `3` — наблюдатель",
      en: "Changes the target's game mode. All valid values & shortcuts:\n• `survival` / `s` / `0`\n• `creative` / `c` / `1`\n• `adventure` / `a` / `2`\n• `spectator` / `sp` / `3`"
    },
    example: `# Смена режима полным именем или сокращением
set player's gamemode to creative
set gamemode of all players to survival
set game mode of arg-1 to spectator`,
    since: "0.1.2", related: ["eff-flying"]
  },
  {
    id: "eff-flying", category: "effects",
    name: { ru: "Полёт", en: "Flying" },
    syntax: [
      "set flying of <target> to true",
      "set flying of <target> to false",
      "set flight of <target> to true",
      "set player's flying to false"
    ],
    desc: {
      ru: "Включает или выключает полёт в выживании/приключении. Допустимые значения: `true` (`yes`, `on`, `1`) — выдаёт право полёта и поднимает в воздух; `false` (`no`, `off`, `0`) — забирает полёт. В креативе и наблюдателе право полёта не снимается.",
      en: "Enables or disables flight in survival/adventure. Values: `true` (`yes`, `on`, `1`) grants flight and takes off; `false` (`no`, `off`, `0`) revokes flight. Creative and spectator keep their ability."
    },
    example: `# Переключатель /fly
command /fly:
	permission: server.fly
	if player is flying:
		set flying of player to false
		send "&7Полёт выключен" to player
	else:
		set flying of player to true
		send "&aПолёт включён!" to player`,
    since: "0.1.2", related: ["eff-gamemode"]
  },
  {
    id: "eff-give-effect", category: "effects",
    name: { ru: "Эффект зелья", en: "Potion effect" },
    syntax: [
      "give <target> effect <id> for <number> seconds",
      "give <target> effect <id> for <number> seconds level <number>"
    ],
    desc: {
      ru: "Накладывает эффект зелья. `level 1` — I (по умолчанию), `level 2` — II и т.д. Единицы: `seconds`, `second`, `secs`, `sec`. Популярные ванильные id: `speed`, `slowness`, `haste`, `mining_fatigue`, `strength`, `instant_health`, `instant_damage`, `jump_boost`, `nausea`, `regeneration`, `resistance`, `fire_resistance`, `water_breathing`, `invisibility`, `blindness`, `night_vision`, `hunger`, `weakness`, `poison`, `wither`, `health_boost`, `absorption`, `saturation`, `glowing`, `levitation`, `luck`, `slow_falling`, `conduit_power`, `dolphins_grace`, `darkness`, а также модовые `othermod:frost`.",
      en: "Applies a potion effect. `level 1` is I (default), `level 2` is II, etc. Time aliases: `seconds`, `second`, `secs`, `sec`. Common vanilla ids: `speed`, `slowness`, `haste`, `mining_fatigue`, `strength`, `instant_health`, `instant_damage`, `jump_boost`, `nausea`, `regeneration`, `resistance`, `fire_resistance`, `water_breathing`, `invisibility`, `blindness`, `night_vision`, `hunger`, `weakness`, `poison`, `wither`, `health_boost`, `absorption`, `saturation`, `glowing`, `levitation`, `luck`, `slow_falling`, `conduit_power`, `dolphins_grace`, `darkness`, plus modded `othermod:frost`."
    },
    example: `# Баффы одному игроку или группе
give player effect speed for 60 seconds level 2
give player effect night_vision for 300 seconds
give @a[distance=..10] effect regeneration for 10 seconds level 2`,
    since: "0.1.2", related: ["eff-remove-effect","eff-clear-effects"]
  },
  {
    id: "eff-remove-effect", category: "effects",
    name: { ru: "Снять эффект", en: "Remove effect" },
    syntax: ["remove effect <id> from <target>"],
    desc: {
      ru: "Снимает один эффект зелья.",
      en: "Removes one potion effect."
    },
    example: `# Снять конкретный эффект зелья
remove effect poison from player
remove effect invisibility from all players`,
    since: "0.1.2", related: ["eff-clear-effects","eff-give-effect"]
  },
  {
    id: "eff-clear-effects", category: "effects",
    name: { ru: "Снять все эффекты", en: "Clear effects" },
    syntax: [
      "clear effects of <target>",
      "clear all effects of <target>"
    ],
    desc: {
      ru: "Снимает все эффекты зелий. `clear all effects` — то же самое.",
      en: "Removes every potion effect. `clear all effects` is the same."
    },
    example: `# Очистить все активные эффекты зелий
clear effects of player
clear all effects of all players`,
    since: "0.1.2", related: ["eff-remove-effect","eff-give-effect"]
  },
  {
    id: "eff-xp", category: "effects",
    name: { ru: "Дать опыт", en: "Give experience" },
    syntax: [
      "give <number> xp to <target>",
      "give <number> experience to <target>"
    ],
    desc: {
      ru: "Добавляет очки опыта, не уровни. Число может быть отрицательным.",
      en: "Adds experience points, not levels. The number may be negative."
    },
    example: `# Добавить или отнять очки опыта (не уровни)
give 100 xp to player
give -25 experience to player`,
    since: "0.1.2", related: ["eff-give-levels","eff-set-xp"]
  },
  {
    id: "eff-give-levels", category: "effects",
    name: { ru: "Дать уровни", en: "Give levels" },
    syntax: [
      "give <number> levels to <target>",
      "give <number> level to <target>"
    ],
    desc: {
      ru: "Прибавляет уровни опыта. Число может быть отрицательным.",
      en: "Adds experience levels. The number may be negative."
    },
    example: `# Добавить или снять уровни опыта
give 3 levels to player
give -1 level to player`,
    since: "0.1.2", related: ["eff-xp","eff-set-xp"]
  },
  {
    id: "eff-set-xp", category: "effects",
    name: { ru: "Задать уровень", en: "Set experience level" },
    syntax: [
      "set xp level of <target> to <number>",
      "set level of <target> to <number>",
      "set player's xp level to <number>",
      "set player's level to <number>"
    ],
    desc: {
      ru: "Ставит уровень опыта. `level` — то же, что `xp level`.",
      en: "Sets the experience level. `level` is the same as `xp level`."
    },
    example: `# Установить точный уровень опыта
set xp level of player to 30
set player's level to 0`,
    since: "0.1.2", related: ["eff-xp","eff-give-levels"]
  },
  {
    id: "eff-console-command", category: "effects",
    name: { ru: "Команда от консоли", en: "Console command" },
    syntax: [
      "execute console command <expr>",
      "console command <expr>",
      "run console command <expr>",
      "make console execute|run command <expr>",
      "execute|run command <expr> as console"
    ],
    desc: {
      ru: "Выполняет команду с правами **консоли** (`/` в начале не обязателен). Принимает строку в кавычках или любое выражение (например переменную `{cmd}`). Начиная с **v1.5.1**, незаданные опциональные аргументы команды (`%arg-2%`, `%args%`) и `null`-параметры функций больше не подставляются как буквальная строка `<none>`, а аккуратно опускаются. Выключается `allowCommandEffects = false`. Из эффект-команд в чате — только операторам.",
      en: "Runs a command with **console** permissions (leading `/` optional). Accepts a quoted string or any expression (such as `{cmd}`). Since **v1.5.1**, unset optional command arguments (`%arg-2%`, `%args%`) and `null` function parameters are omitted cleanly instead of passing a literal `<none>` string. Disabled by `allowCommandEffects = false`. From chat effect commands — operators only."
    },
    example: `# Выполнение команды от имени консоли сервера (включая аргументы)
command /day [text]:
	permission: 2
	execute console command "time set day"
	make console execute command "weather clear %arg-1%"`,
    since: "0.1.2", related: ["eff-player-command","cfg-allowCommandEffects"]
  },
  {
    id: "eff-player-command", category: "effects",
    name: { ru: "Команда от игрока", en: "Make player run command" },
    syntax: [
      "make <target> execute command <expr>",
      "make <target> command <expr>",
      "make <target> run command <expr>",
      "execute|run player command <expr>",
      "execute|run command <expr> as <target>",
      "sudo <target> <expr>"
    ],
    desc: {
      ru: "Каждый игрок цели выполняет команду со своими правами. Принимает строку или любое выражение. С **v1.5.1** при запуске из консоли, `on load` или `every` плейсхолдер `%player%` вычисляется отдельно для каждого целевого игрока (а не как `<none>`), а незаданные опциональные аргументы не превращаются в `<none>`. Выключается `allowCommandEffects = false`.",
      en: "Each target player runs the command with their own permissions. Accepts a string or any expression. Since **v1.5.1**, when run from console, `on load`, or `every`, `%player%` resolves per target player instead of `<none>`, and unset optional arguments are cleanly omitted. Disabled by `allowCommandEffects = false`."
    },
    example: `# Выполнить команду от имени игрока (работает и из консоли!)
make player execute command "spawn"
make all players execute command "me (%player%) готов к игре!"
sudo arg-1 "kit starter"`,
    since: "0.1.2", related: ["eff-console-command"]
  },
  {
    id: "eff-kick", category: "effects",
    name: { ru: "Кикнуть", en: "Kick" },
    syntax: [
      "kick <target>",
      "kick <target> due to \"<reason>\"",
      "kick <target> because \"<reason>\""
    ],
    desc: {
      ru: "Отключает игроков цели. Без причины сообщение — `Kicked`.",
      en: "Disconnects the target players. Without a reason the message is `Kicked`."
    },
    example: `# Кикнуть одного игрока или всех с причиной
command /kickall:
	permission: 2
	kick all players due to "Перезапуск сервера"

kick targeted player because "Нарушение правил"`,
    since: "0.2.0", related: ["eff-ban","eff-op","eff-deop","target-all"]
  },
  {
    id: "eff-ban", category: "effects",
    name: { ru: "Забанить", en: "Ban" },
    syntax: [
      "ban <target>",
      "ban <target> due to \"<reason>\"",
      "ban <target> because \"<reason>\"",
      "ban <target> for \"<reason>\""
    ],
    desc: {
      ru: "Пишет игрока в бан-лист сервера и отключает, если он онлайн. Без причины сообщение — `Banned`. Имя оффлайн банится, только если этот профиль уже заходил на сервер. `kick` по-прежнему только отключает и не пишет в бан-лист.",
      en: "Adds the player to the server ban list and disconnects them if they are online. Without a reason the message is `Banned`. An offline name is banned only when that profile has already joined this server. `kick` still only disconnects and does not write the ban list."
    },
    example: `# Бан онлайн-игрока и оффлайн-ника
command /banplayer <player> [text]:
	permission: 2
	if arg-2 is set:
		ban arg-1 due to arg-2
	else:
		ban arg-1 due to "Нарушение правил"

command /banoffline <text>:
	permission: 2
	ban arg-1 for "Реклама"`,
    since: "0.4.4", related: ["eff-kick","cond-banned","target-named"]
  },
  {
    id: "eff-lp-permission", category: "effects",
    name: { ru: "Право LuckPerms", en: "LuckPerms permission" },
    syntax: [
      "set permission <node> of <target> to true|false [for <number> seconds|minutes|hours|days]",
      "add permission <node> to <target> [for <number> seconds|minutes|hours|days]",
      "give permission <node> to <target>",
      "remove permission <node> from <target>",
      "clear permissions of <target>",
      "add permission <node> to group <name> [for <duration>]",
      "remove permission <node> from group <name>",
      "set permission <node> of group <name> to true|false [for <duration>]"
    ],
    desc: {
      ru: "Управляет правами LuckPerms для игрока (онлайн или оффлайн) или для группы (`group \"vip\"`). В конце можно указать срок действия: `for <число> seconds|minutes|hours|days`. `set ... to false` записывает явный запрет. `clear permissions of <цель>` стирает обычные и regex-права, группы не трогает.",
      en: "Manages LuckPerms permissions for a player (online or offline) or a group (`group \"vip\"`). Optional expiry: `for <number> seconds|minutes|hours|days`. `set ... to false` stores an explicit deny. `clear permissions` clears regular/regex nodes without touching groups."
    },
    example: `# Права для игрока (постоянные и временные)
add permission "scriptcraft.shop" to player
set permission "essentials.fly" of player to false
add permission "temp.fly" to player for 2 hours
remove permission "scriptcraft.shop" from "Steve"

# Права для группы LuckPerms
add permission "my.feature" to group "default"
remove permission "my.feature" from group "vip"
set permission "server.beta" of group "tester" to true for 7 days`,
    since: "0.4.5", related: ["eff-lp-group","cond-permission","cond-group"]
  },
  {
    id: "eff-lp-group", category: "effects",
    name: { ru: "Группа LuckPerms", en: "LuckPerms group" },
    syntax: [
      "add group <name> to <target>",
      "give group <name> to <target>",
      "remove group <name> from <target>",
      "set group of <target> to <name>",
      "set primary group of <target> to <name>",
      "clear groups of <target>"
    ],
    desc: {
      ru: "Добавляет или снимает наследование группы. `set group` и `set primary group` делают группу основной и добавляют её в наследование. `clear groups` снимает наследование и ставит основную группу `default`. Имя приводится к нижнему регистру. Срок — `for <число> days` (и seconds, minutes, hours). Оффлайн-имя пишется, если профиль уже есть на сервере.",
      en: "Adds or removes a group inheritance. `set group` and `set primary group` make that group primary and add the inheritance. `clear groups` removes inheritance and sets the primary group to `default`. The name is lowercased. A duration is `for <number> days` (also seconds, minutes, hours). An offline name is written when the server already has that profile."
    },
    example: `# Выдать временную группу, сменить основную или очистить
add group "vip" to player for 7 days
set primary group of player to "member"
remove group "vip" from "Steve"
clear groups of player`,
    since: "0.4.5", related: ["eff-lp-permission","cond-group","expr-lp"]
  },
  {
    id: "eff-lp-prefix", category: "effects",
    name: { ru: "Префикс LuckPerms", en: "LuckPerms prefix" },
    syntax: [
      "set prefix of <target> to <text>",
      "add prefix <text> to <target>",
      "remove prefix of <target>",
      "clear prefixes of <target>"
    ],
    desc: {
      ru: "Префикс в чате LuckPerms. Цвета `&` работают. Приоритет по умолчанию 100: `with priority 200`. `set` без приоритета заменяет все префиксы, с приоритетом — только этот вес. `add` не стирает остальные. `remove` без приоритета стирает все, с приоритетом — один вес. Срок и приоритет можно писать в любом порядке: `for 1 hour with priority 10`.",
      en: "A LuckPerms chat prefix. `&` colours work. The default priority is 100: `with priority 200`. `set` without a priority replaces every prefix; with a priority it replaces only that weight. `add` leaves the others. `remove` without a priority clears all, with a priority only that weight. Duration and priority can be written in either order: `for 1 hour with priority 10`."
    },
    example: `# Префиксы с цветами, приоритетом и сроком
set prefix of player to "&6[VIP] "
add prefix "&c[Админ] " to player with priority 200
add prefix "&b[Ивент] " to player for 1 hour with priority 150
remove prefix of player with priority 200
clear prefixes of player`,
    since: "0.4.5", related: ["eff-lp-suffix","expr-lp","expr-colors"]
  },
  {
    id: "eff-lp-suffix", category: "effects",
    name: { ru: "Суффикс LuckPerms", en: "LuckPerms suffix" },
    syntax: [
      "set suffix of <target> to <text>",
      "add suffix <text> to <target>",
      "remove suffix of <target>",
      "clear suffixes of <target>"
    ],
    desc: {
      ru: "Суффикс LuckPerms. Те же правила, что у префикса: цвета `&`, `with priority`, `for <срок>`, `set` заменяет, `add` добавляет, `clear suffixes` стирает все.",
      en: "A LuckPerms suffix. Same rules as a prefix: `&` colours, `with priority`, `for <duration>`, `set` replaces, `add` adds, `clear suffixes` removes all."
    },
    example: `# Суффиксы с приоритетом и сроком
set suffix of player to " &7новичок"
add suffix " &e★" to player with priority 50 for 1 day
clear suffixes of player`,
    since: "0.4.5", related: ["eff-lp-prefix","expr-lp"]
  },
  {
    id: "eff-lp-meta", category: "effects",
    name: { ru: "Meta LuckPerms", en: "LuckPerms meta" },
    syntax: [
      "set meta <key> of <target> to <value>",
      "remove meta <key> of <target>",
      "clear meta of <target>"
    ],
    desc: {
      ru: "Произвольная meta-запись LuckPerms. Ключ и значение — выражения. `clear meta` стирает все meta-ключи игрока и не трогает префикс, суффикс и группы.",
      en: "An arbitrary LuckPerms meta entry. The key and the value are expressions. `clear meta` removes every meta key of the player and leaves the prefix, suffix and groups."
    },
    example: `# Запись, чтение и удаление meta-ключей LuckPerms
set meta "chat_color" of player to "&b"
set {-col} to meta "chat_color" of player
send "%{-col}%Цветной текст!" to player
remove meta "chat_color" of player`,
    since: "0.4.5", related: ["eff-lp-prefix","expr-lp"]
  },
  {
    id: "eff-op", category: "effects",
    name: { ru: "Сделать оператором", en: "Op" },
    syntax: ["op <target>"],
    desc: {
      ru: "Добавляет игрока в список операторов сервера. Права применяются сразу.",
      en: "Adds the player to the server operator list. Permissions apply immediately."
    },
    example: `# Выдать права оператора
command /grantop <player>:
	permission: 4
	op arg-1
	send "&aИгроку %arg-1% выданы права оператора" to player`,
    since: "0.2.0", related: ["eff-deop","cond-player","eff-kick"]
  },
  {
    id: "eff-deop", category: "effects",
    name: { ru: "Снять оператора", en: "Deop" },
    syntax: ["deop <target>"],
    desc: {
      ru: "Убирает игрока из списка операторов сервера. Права применяются сразу.",
      en: "Removes the player from the server operator list. Permissions apply immediately."
    },
    example: `# Снять права оператора
command /revokeop <player>:
	permission: 4
	deop arg-1
	send "&eС игрока %arg-1% сняты права оператора" to player`,
    since: "0.2.0", related: ["eff-op","cond-player","eff-kick"]
  },
  {
    id: "eff-say", category: "effects",
    name: { ru: "Сказать в чат", en: "Say" },
    syntax: [
      "make <target> say \"<text>\"",
      "make <target> chat \"<text>\""
    ],
    desc: {
      ru: "Показывает строку в чате как сообщение этого игрока. `chat` — то же, что `say`.",
      en: "Shows the line in chat as that player's message. `chat` is the same as `say`."
    },
    example: `# Отправить сообщение в чат от лица игрока
make player say "Всем привет!"
make targeted player chat "Я сдаюсь!"`,
    since: "0.2.0", related: ["eff-log","eff-broadcast","eff-send"]
  },
  {
    id: "eff-log", category: "effects",
    name: { ru: "Записать в лог", en: "Log" },
    syntax: ["log \"<text>\""],
    desc: {
      ru: "Пишет строку в лог сервера (`[Script]`). Игроки её не видят.",
      en: "Writes the line to the server log (`[Script]`). Players do not see it."
    },
    example: `# Запись событий в консоль/лог сервера (игроки не видят)
log "[Shop] %player% купил алмаз за 50 монет"
log "[Admin] %player% выполнил /reset"`,
    since: "0.2.0", related: ["eff-say","eff-broadcast"]
  },
  {
    id: "eff-stop", category: "effects",
    name: { ru: "stop", en: "stop" },
    syntax: ["stop"],
    desc: {
      ru: "Прерывает остальные действия этого запуска (в том числе код после `if` и следующие проходы `loop`).",
      en: "Stops the rest of this run (including code after the `if` and further `loop` passes)."
    },
    example: `# Прервать выполнение команды/функции при ошибке
command /vip:
	if {rank::%player%} is not "vip":
		send "&cТолько для VIP!" to player
		stop
	give player diamond 1
	send "&aНаграда выдана!" to player`,
    since: "0.2.0", related: ["eff-cancel","struct-if"]
  },
  {
    id: "eff-cancel", category: "effects",
    name: { ru: "Отменить событие", en: "Cancel event" },
    syntax: [
      "cancel event",
      "cancel the event",
      "uncancel event",
      "uncancel the event"
    ],
    desc: {
      ru: "`cancel event` выставляет флаг отмены, `uncancel event` (с 1.4.9) снимает его. Действует последнее выполненное решение в рамках одного события до возврата управления игре. Отмена не останавливает код и не откатывает команды, уже выполненные скриптом. Пишите решение до `wait`. Запреты других модов и правил региона остаются в силе. В `every` и теле пользовательской команды флаг не меняет действия игры.",
      en: "`cancel event` sets the cancellation flag. `uncancel event` (since 1.4.9) clears it. The last decision in this event before control returns to the game wins. Cancellation leaves further lines running and keeps any effects already executed. Decide before `wait`. Restrictions from other mods and region rules still apply. The flag has no game action to affect inside `every` or a custom command body."
    },
    example: `# Отмена чата, урона или ломания блока
on chat:
	if message contains "http://":
		cancel event
		send "&cСсылки запрещены!" to player

on break:
	if %block% is "minecraft:spawner":
		cancel event`,
    since: "0.2.0", related: ["event-cancellation","event-jump","event-sprint","event-chat","event-break","event-death","eff-stop"]
  },
  {
    id: "eff-time", category: "effects",
    name: { ru: "Время", en: "Time" },
    syntax: [
      "set time to day",
      "set time to noon",
      "set time to night",
      "set time to midnight",
      "set time to <ticks>"
    ],
    desc: {
      ru: "Устанавливает время суток во всех мирах. Именованные значения: `day` (`1000` тиков — утро), `noon` (`6000` — полдень), `night` (`13000` — ночь), `midnight` (`18000` — полночь). Также можно указать любое число тиков от `0` до `24000` (например `12000` — закат).",
      en: "Sets time of day in all worlds. Named presets: `day` (`1000` ticks), `noon` (`6000`), `night` (`13000`), `midnight` (`18000`). Or any tick number `0`–`24000` (e.g. `12000` for sunset)."
    },
    example: `# Именованные пресеты и точные тики
set time to day
set time to midnight
set time to 12000   # закат`,
    since: "0.2.0", related: ["eff-weather"]
  },
  {
    id: "eff-weather", category: "effects",
    name: { ru: "Погода", en: "Weather" },
    syntax: [
      "set weather to clear",
      "set weather to sun",
      "set weather to rain",
      "set weather to thunder",
      "set weather to storm",
      "set weather to rain for <seconds> seconds",
      "set weather to thunder for <seconds> seconds"
    ],
    desc: {
      ru: "Меняет погоду во всех мирах. Все допустимые варианты: `clear` / `sun` (ясно), `rain` (дождь), `thunder` / `storm` (гроза). С хвостом `for <N> seconds` задаётся длительность погоды.",
      en: "Changes weather in all worlds. Options: `clear` / `sun`, `rain`, `thunder` / `storm`. Optional `for <N> seconds` sets duration."
    },
    example: `# Ясная погода или гроза на заданное время
set weather to clear
set weather to rain for 120 seconds
set weather to storm for 60 seconds`,
    since: "0.2.0", related: ["eff-time"]
  },
  {
    id: "eff-lightning", category: "effects",
    name: { ru: "Молния", en: "Lightning" },
    syntax: [
      "strike lightning at <target>",
      "strike lightning at <x> <y> <z>",
      "strike lightning at <location>"
    ],
    desc: {
      ru: "Бьёт молнией по игрокам цели, по координатам или по локации (`location of targeted block`, `{дом}`). Координаты — в мире игрока из контекста, иначе в обычном мире.",
      en: "Strikes the target players, coordinates, or a location (`location of targeted block`, `{home}`). Coordinates use the context player's world, otherwise the overworld."
    },
    example: `# Настоящая молния (наносит урон и поджигает)
strike lightning at targeted player
strike lightning at location of targeted block
strike lightning at 0 64 0`,
    since: "0.2.0", related: ["eff-explode","eff-set-block","target-targeted","expr-location"]
  },
  {
    id: "eff-set-block", category: "effects",
    name: { ru: "Поставить блок", en: "Set block" },
    syntax: [
      "set block at <x> <y> <z> to <block>",
      "set block at <location | location of loop-block | loop-block | loop-location> to <block>",
      "set loop-block | event-block | targeted block to <block>",
      "set block at <x> <y> <z | location | targeted block> to <block> with properties <\"k=v,...\"> [and nbt <\"{...}\">]",
      "set block at <x> <y> <z | location | targeted block> to <block> with nbt <\"{...}\">"
    ],
    desc: {
      ru: "Ставит блок в мире (обычный, ванильный, с 3D-моделью или Geo). Поддерживает прямую запись (`set loop-block to stone`, `set event-block to air`), любые выражения локации (`set block at location of loop-block to ...`, `set block at loop-location to ...`, `set block at loop-block ~~vector(0, 1, 0) to ...`), а также указание свойств состояния и NBT как прямо в строке блока (`\"minecraft:chest[facing=south]{CustomName:'\\\"Safe\\\"'}\"`), так и отдельными фразами `with properties \"...\"` / `with nbt \"...\"`. `air` убирает блок. `targeted block` — блок, на который смотрит игрок.",
      en: "Places a block in the world (vanilla, custom JSON model, or 3D Geo). Supports direct targets (`set loop-block to stone`, `set event-block to air`), any location expression (`set block at location of loop-block to ...`, `set block at loop-location to ...`, `set block at loop-block ~~vector(0, 1, 0) to ...`), and blockstate properties / BlockEntity NBT either inline (`\"minecraft:chest[facing=south]{CustomName:'\\\"Safe\\\"'}\"`), or via `with properties \"...\"` / `with nbt \"...\"`. `air` removes the block. `targeted block` is the block the player is looking at."
    },
    example: {
      ru: `# Установка блока, состояний и NBT
set block at 10 64 10 to stone
set block at location of loop-block to oak_stairs with properties "facing=north"
set loop-block to air
set block at targeted block to "minecraft:lever[face=wall,facing=north,powered=true]"
set block at ~~vector(0, 1, 0) to chest with properties "facing=south" and nbt "{CustomName:'\"Supply Crate\"'}"`,
      en: `# Placing blocks, blockstates, and NBT
set block at 10 64 10 to stone
set block at location of loop-block to oak_stairs with properties "facing=north"
set loop-block to air
set block at targeted block to "minecraft:lever[face=wall,facing=north,powered=true]"
set block at ~~vector(0, 1, 0) to chest with properties "facing=south" and nbt "{CustomName:'\"Supply Crate\"'}"`
    },
    since: "0.4.4", related: ["expr-location","expr-targeted-block","struct-function"]
  },
  {
    id: "eff-explode", category: "effects",
    name: { ru: "Взрыв", en: "Explosion" },
    syntax: [
      "explode at <target>",
      "explode at <x> <y> <z>",
      "explode at <location>",
      "explode at <target> with force <0-8>",
      "explode at <location> with force <0-8>"
    ],
    desc: {
      ru: "Взрыв у игроков цели, по координатам или по локации. Сила 0–8, по умолчанию 3. Блоки ломаются. Координаты — в мире игрока из контекста, иначе в обычном мире. `power` — то же, что `force`.",
      en: "An explosion at the target players, at coordinates, or at a location. Force is 0–8, default 3. Blocks break. Coordinates use the context player's world, otherwise the overworld. `power` is the same as `force`."
    },
    example: `# Взрыв с разрушением блоков (сила 0–8, по умолчанию 3)
explode at player with force 2
explode at location of targeted block with power 4`,
    since: "0.2.0", related: ["eff-lightning","expr-location"]
  },
  {
    id: "eff-velocity", category: "effects",
    name: { ru: "Скорость (вектор движения)", en: "Velocity" },
    syntax: [
      "set velocity of <target> to <x> <y> <z>",
      "set velocity of <target> to vector(<x>, <y>, <z>)",
      "set player's velocity to vector(<x>, <y>, <z>)"
    ],
    desc: {
      ru: "Задаёт скорость игрока по трём осям — тремя числами или через `vector(x, y, z)`.",
      en: "Sets the player's velocity on the three axes — either as three numbers or via `vector(x, y, z)`."
    },
    example: `# Подбросить игрока вертикально вверх или задать вектор
set velocity of player to 0 1.2 0
set player's velocity to vector(0.5, 0.9, 0.0)`,
    since: "0.2.0", related: ["eff-launch","eff-teleport","expr-location"]
  },
  {
    id: "eff-launch", category: "effects",
    name: { ru: "Толчок", en: "Launch" },
    syntax: [
      "launch <target> upwards",
      "launch <target> forwards",
      "launch <target> upwards by <speed>",
      "launch <target> forwards by <speed>"
    ],
    desc: {
      ru: "Подбрасывает цель вверх (`upwards`) или толкает вперёд по направлению взгляда (`forwards`). По умолчанию вверх ~`1.2`, вперёд ~`1.5`, максимум `−8…8`. Вместо `by` можно писать `with speed`.",
      en: "Launches targets `upwards` or `forwards` along their look direction. Defaults: up ~`1.2`, forward ~`1.5`, clamped to `−8…8`. `with speed` is an alias for `by`."
    },
    example: `# Прыжок вверх и рывок вперёд
command /jump:
	launch player upwards by 1.3

command /dash:
	launch player forwards with speed 2.0`,
    since: "0.2.0", related: ["eff-velocity","eff-teleport"]
  },
  {
    id: "eff-spawn", category: "effects",
    name: { ru: "Точка возрождения", en: "Spawn point" },
    syntax: [
      "set spawn of <target>",
      "set spawn of <target> to <x> <y> <z>",
      "set spawn of <target> to <location>"
    ],
    desc: {
      ru: "Без координат ставит точку возрождения там, где стоит игрок (в его мире). С координатами — в его текущем мире. С локацией — в мире и точке этой локации. Телепорт туда — `teleport ... to spawn`.",
      en: "Without coordinates, sets the respawn point where the player stands (in their world). With coordinates — in their current world. With a location — in that location's world and point. Teleporting there is `teleport ... to spawn`."
    },
    example: `# Сохранить точку возрождения и вернуться на неё
command /sethome:
	set spawn of player
	send "&aТочка дома сохранена!" to player

command /home:
	teleport player to spawn`,
    since: "0.2.0", related: ["eff-teleport","event-death","event-respawn"]
  },
  {
    id: "eff-drop", category: "effects",
    name: { ru: "Бросить предмет", en: "Drop item" },
    syntax: [
      "drop <item> at <target>",
      "drop <amount> <item> at <target>",
      "drop <item> at <location>"
    ],
    desc: {
      ru: "Роняет предмет у ног игроков цели или в точке локации (не в инвентарь). Предмет может быть `player's tool`, `{слот}` или id с nbt, как у `give`.",
      en: "Drops the item at the target players' feet or at a location (not into the inventory). The item may be `player's tool`, `{slot}` or an id with nbt, the same as `give`."
    },
    example: `# Бросить предмет на землю (у игрока или на локации)
drop 4 diamond at player
drop 1 diamond_sword{Unbreakable:1b} at location of targeted block
drop player's tool at player`,
    since: "0.2.0", related: ["eff-give-item","event-drop","event-pickup"]
  },
  {
    id: "eff-walk-speed", category: "effects",
    name: { ru: "Скорость ходьбы", en: "Walk speed" },
    syntax: [
      "set walk speed of <target> to <number>",
      "set player's walk speed to <number>"
    ],
    desc: {
      ru: "Скорость ходьбы. У ванили это `0.1`, диапазон 0–1.",
      en: "Walk speed. Vanilla uses `0.1`. The range is 0–1."
    },
    example: `# Ускорить игрока (ваниль = 0.1, диапазон 0..1)
set walk speed of player to 0.25
# Вернуть стандартную скорость
set player's walk speed to 0.1`,
    since: "0.2.0", related: ["eff-fly-speed","expr-property"]
  },
  {
    id: "eff-fly-speed", category: "effects",
    name: { ru: "Скорость полёта", en: "Fly speed" },
    syntax: [
      "set fly speed of <target> to <number>",
      "set flying speed of <target> to <number>",
      "set player's fly speed to <number>"
    ],
    desc: {
      ru: "Скорость полёта. У ванили это `0.05`, диапазон 0–1. `flying speed` — то же, что `fly speed`.",
      en: "Fly speed. Vanilla uses `0.05`. The range is 0–1. `flying speed` is the same as `fly speed`."
    },
    example: `# Ускорить полёт (ваниль = 0.05, диапазон 0..1)
set fly speed of player to 0.15
# Вернуть стандартную скорость полёта
set player's fly speed to 0.05`,
    since: "0.2.0", related: ["eff-walk-speed","eff-flying","expr-property"]
  },
  {
    id: "eff-air", category: "effects",
    name: { ru: "Воздух", en: "Air" },
    syntax: [
      "set air of <target> to <number>",
      "set oxygen of <target> to <number>",
      "set player's air to <number>"
    ],
    desc: {
      ru: "Запас воздуха. Обрезается по максимуму игрока. `oxygen` — то же, что `air`.",
      en: "Air supply. Clamped to the player's maximum. `oxygen` is the same as `air`."
    },
    example: `# Восстановить запас воздуха под водой (ванильный максимум = 300)
set air of player to 300
set oxygen of all players to 300`,
    since: "0.2.0", related: ["expr-property"]
  },
  {
    id: "eff-absorption", category: "effects",
    name: { ru: "Абсорбция", en: "Absorption" },
    syntax: [
      "set absorption of <target> to <number>",
      "set player's absorption to <number>"
    ],
    desc: {
      ru: "Ставит жёлтые сердца абсорбции.",
      en: "Sets the yellow absorption hearts."
    },
    example: `# Выдать 4 жёлтых сердца (8 единиц абсорбции)
set absorption of player to 8
# Снять абсорбцию
set player's absorption to 0`,
    since: "0.2.0", related: ["eff-set-health","expr-property"]
  },
  {
    id: "eff-close-inventory", category: "effects",
    name: { ru: "Закрыть инвентарь", en: "Close inventory" },
    syntax: ["close inventory of <target>"],
    desc: {
      ru: "Закрывает открытый сундук или верстак.",
      en: "Closes an open chest or crafting table."
    },
    example: `# Принудительно закрыть сундук/верстак у игрока
close inventory of player
close inventory of all players`,
    since: "0.2.0", related: ["eff-clear-inventory","event-open"]
  },
  {
    id: "eff-wake", category: "effects",
    name: { ru: "Разбудить", en: "Wake up" },
    syntax: [
      "wake up <target>",
      "wake <target> up"
    ],
    desc: {
      ru: "Будит игрока, если он спит.",
      en: "Wakes the player if they are sleeping."
    },
    example: `# Разбудить всех спящих игроков утром
wake up all players`,
    since: "0.2.0", related: ["cond-player"]
  },
  {
    id: "cond-compare", category: "conditions",
    name: { ru: "Равно / не равно (и списки значений через or / and)", en: "Equals / not equals (& multi-value or / and lists)" },
    syntax: [
      "<value> is <value> [or <value2> ...]",
      "<value> is not <value> [or|and <value2> ...]",
      "<value> = <value>",
      "<value> == <value>",
      "<value> != <value>"
    ],
    desc: {
      ru: "Числа сравниваются как числа, текст — без учёта регистра. Справа можно перечислить несколько значений через `or` / `and`: например `if arg-1 is \"on\" or \"enable\":` или `if arg-1 is not \"on\" or \"off\":` (при отрицании `is not A or B` означает «ни A, ни B»).",
      en: "Numbers compare as numbers, text case-insensitively. You can list multiple right-hand values with `or` / `and`: e.g. `if arg-1 is \"on\" or \"enable\":` or `if arg-1 is not \"on\" or \"off\":` (for negated checks, `is not A or B` means neither A nor B)."
    },
    example: `# Сравнение с одним или несколькими значениями через or / and
if {rank::%player%} is "vip" or "premium" or "admin":
	send "&6VIP-доступ открыт!" to player

# Отрицание списка значений: «ни on, ни off»
if arg-1 is not "on" or "off":
	send "&cУкажите on или off!" to player

# Операторы =, ==, != для чисел и строк
if {level::%player%} == 10:
	send "&aДостигнут 10 уровень!" to player
if {team::%player%} != "red":
	send "&7Вы не в красной команде" to player`,
    since: "0.1.0", related: ["struct-if","cond-number","cond-text-match"]
  },
  {
    id: "cond-number", category: "conditions",
    name: { ru: "Сравнение чисел", en: "Number comparison" },
    syntax: [
      "<value> > <value>",
      "<value> < <value>",
      "<value> >= <value>",
      "<value> <= <value>"
    ],
    desc: {
      ru: "Если хоть одна сторона не число — условие ложно.",
      en: "If either side is not a number, the condition is false."
    },
    example: `# Проверка баланса перед покупкой
if {coins::%player%} >= 50:
	remove 50 from {coins::%player%}
	give player diamond 1
else:
	send "&cНедостаточно монет!" to player

# Проверка здоровья и высоты игрока
if health of player <= 6 and y of player < 0:
	send "&cОпасно! Низкое здоровье в глубине!" to player`,
    since: "0.1.0", related: ["cond-compare"]
  },
  {
    id: "cond-var-set", category: "conditions",
    name: { ru: "Переменная задана", en: "Variable is set" },
    syntax: [
      "{<name>} is set",
      "{<name>} is not set"
    ],
    desc: {
      ru: "Есть ли значение у переменной.",
      en: "Whether the variable has a value."
    },
    example: `# Значение по умолчанию при первом использовании
if {coins::%player%} is not set:
	set {coins::%player%} to 100

# Проверка, сохранён ли дом
if {home::%player%} is set:
	teleport player to {home::%player%}
else:
	send "&cДом ещё не установлен! Используйте /sethome" to player`,
    since: "0.1.0", related: ["eff-delete-var"]
  },
  {
    id: "cond-target-set", category: "conditions",
    name: { ru: "Есть ли игроки в цели", en: "Target is set" },
    syntax: [
      "<target> is set",
      "<target> is not set"
    ],
    desc: {
      ru: "Есть ли хоть один игрок в цели (для `targeted player`, `players in radius ...`, `all players`, `@a[...]`, `player`). Для имени игрока не работает — `\"Steve\" is set` сравнивается как текст.",
      en: "Whether the target has at least one player (for `targeted player`, `players in radius ...`, `all players`, `@a[...]`, `player`). Does not work for a player name — `\"Steve\" is set` is compared as text."
    },
    example: `# Проверка, смотрит ли игрок на другого игрока
if targeted player is set:
	send "&aВы смотрите на %targeted%" to player
else:
	send "&7Вы ни на кого не смотрите" to player

# Проверка, есть ли игроки рядом
if other players in radius 15 of player is set:
	send "&eРядом есть другие игроки!" to player`,
    since: "0.1.2", related: ["target-targeted","target-radius","ph-targeted"]
  },
  {
    id: "cond-and", category: "conditions",
    name: { ru: "and / or", en: "and / or" },
    syntax: [
      "<condition> and <condition>",
      "<condition> or <condition>"
    ],
    desc: {
      ru: "Связывает условия в одной строке. `and` проверяется раньше `or`. Работает и со сравнениями, и с проверками игрока.",
      en: "Joins conditions in one line. `and` is checked before `or`. Works with comparisons and with player checks."
    },
    example: `# Комбинация and (выше приоритет) и or
if player is sneaking and health of player < 10:
	send "&eТихий и раненый" to player

if player is op or player has permission "server.vip":
	send "&aДоступ разрешён!" to player

# Сложное условие в одной строке
if player is in world overworld and player is holding diamond_sword and {coins::%player%} >= 10:
	send "&aГотов к бою!" to player`,
    since: "0.2.0", related: ["struct-if","cond-player","cond-compare"]
  },
  {
    id: "cond-player", category: "conditions",
    name: { ru: "Состояние игрока", en: "Player state" },
    syntax: [
      "<target> is sneaking",
      "<target> is not sneaking",
      "<target> is sprinting",
      "<target> is walking",
      "<target> is moving",
      "<target> is flying",
      "<target> is sleeping",
      "<target> is burning",
      "<target> is on fire",
      "<target> is op",
      "<target> is alive",
      "<target> is blocking",
      "<target> is gliding",
      "<target> is swimming",
      "<target> is online",
      "<target> is not online",
      "<target> is holding <item>",
      "<target> has <item>",
      "<target> does not have <item>",
      "<target> has permission <0-4>",
      "<target> has permission \"<node>\""
    ],
    desc: {
      ru: "Проверяет состояние каждого игрока цели (если цель пуста — ложь и для `is`, и для `is not`). Все доступные проверки:\n• Движение/действие: `is [not] sneaking` (присел), `is [not] sprinting` (бежит), `is [not] walking` / `is [not] walk` (идёт обычной ходьбой, не бежит и не летит — v1.5.8), `is [not] moving` (движется любым способом — v1.5.8), `is [not] flying` (летит), `is [not] sleeping` (спит), `is [not] blocking` (блокирует щитом), `is [not] gliding` (летит на элитрах), `is [not] swimming` (плывёт).\n• Статус: `is [not] burning` / `is [not] on fire` (горит), `is [not] alive` (жив), `is [not] op` (оператор), `is [not] online` (в сети).\n• Инвентарь: `is [not] holding <предмет>` (держит в основной руке), `has <предмет>` / `does not have <предмет>` (есть где угодно в инвентаре; поддерживается NBT, например `diamond{CustomModelData:1}`).\n• Права: `has permission <0-4>` (уровень OP) или `has permission \"<узел>\"` (LuckPerms / Forge).",
      en: "Checks state for every player in the target (empty target = false for both `is` and `is not`). All checks:\n• Movement/action: `is [not] sneaking`, `is [not] sprinting`, `is [not] walking` / `is [not] walk` (normal walking, not sprinting/flying — v1.5.8), `is [not] moving` (moving by any means — v1.5.8), `is [not] flying`, `is [not] sleeping`, `is [not] blocking`, `is [not] gliding`, `is [not] swimming`.\n• Status: `is [not] burning` / `is [not] on fire`, `is [not] alive`, `is [not] op`, `is [not] online`.\n• Inventory: `is [not] holding <item>` (main hand), `has <item>` / `does not have <item>` (anywhere in inventory; supports NBT).\n• Permissions: `has permission <0-4>` or `has permission \"<node>\"`."
    },
    example: `# Проверка движения и элитр
if player is gliding:
	spawn particle cloud at player count 5

# Проверка предмета в руке и в инвентаре
if player is holding diamond_sword and player has golden_apple:
	send "&aЭкипировка готова!" to player
else if player does not have bread:
	give player bread 8

# Проверка горения
if player is on fire:
	extinguish player
	send "&bВы потушены!" to player`,
    since: "0.2.0", related: ["cond-banned","cond-gamemode","cond-world","cond-and","eff-give-item","cond-permission"]
  },
  {
    id: "cond-banned", category: "conditions",
    name: { ru: "Игрок забанен", en: "Player is banned" },
    syntax: [
      "<target> is banned",
      "<target> is not banned"
    ],
    desc: {
      ru: "Смотрит бан-лист сервера. Для имени, которого нет в сети (`\"Steve\" is banned`), проверяется профиль, если сервер его уже видел. Никого в цели нет и имени нет — условие ложно.",
      en: "Reads the server ban list. A name that is not online (`\"Steve\" is banned`) is checked when the server has already seen that profile. Nobody in the target and no name — the condition is false."
    },
    example: `# Проверка онлайн-игрока и оффлайн-ника
command /checkban <text>:
	if arg-1 is banned:
		send "&cИгрок %arg-1% находится в бане" to player
	else:
		send "&aИгрок %arg-1% не забанен" to player`,
    since: "0.4.4", related: ["eff-ban","eff-kick","cond-player"]
  },
  {
    id: "cond-group", category: "conditions",
    name: { ru: "Группа LuckPerms", en: "LuckPerms group" },
    syntax: [
      "<target> is in group <name>",
      "<target> is not in group <name>"
    ],
    desc: {
      ru: "Игрок в этой группе LuckPerms: основная группа или наследование. Имя — выражение. Никого в цели нет и имени нет — ложь и для `is`, и для `is not`. Имя оффлайн проверяется, если LuckPerms уже загрузил этот профиль. Без LuckPerms условие ложно.",
      en: "The player is in that LuckPerms group: the primary group or an inheritance. The name is an expression. Nobody in the target and no name — false for both `is` and `is not`. An offline name is checked when LuckPerms has already loaded that profile. Without LuckPerms the condition is false."
    },
    example: `# Проверка группы LuckPerms (основной или унаследованной)
if player is in group "vip":
	send "&6Вы в группе VIP!" to player
else if player is in group "admin":
	send "&cВы администратор!" to player

# Проверка оффлайн-игрока
if "Steve" is not in group "vip":
	add group "vip" to "Steve" for 7 days`,
    since: "0.4.5", related: ["eff-lp-group","cond-permission","cond-player"]
  },
  {
    id: "cond-permission", category: "conditions",
    name: { ru: "Есть право (у игрока или группы)", en: "Has permission (player or group)" },
    syntax: [
      "<target> has permission <0-4>",
      "<target> has [the] permission|permissions \"<node>\" [or|and \"<node2>\" ...]",
      "<target> does not have permission \"<node>\" [or|and \"<node2>\" ...]",
      "group \"<name>\" has permission \"<node>\" [or|and \"<node2>\"]",
      "group \"<name>\" does not have permission \"<node>\""
    ],
    desc: {
      ru: "Число 0–4 — ванильный уровень (2 — оператор). Строка — узел прав, например `scriptcraft.shop`. Внутри кавычек работают любые плейсхолдеры и переменные (`if loop-value-1 has permission \"alreadyhasrole.%loop-value-2%\":`), а также перечисление нескольких прав через `or` / `and` (`if player has permission \"role.rp\" or \"role.nonrp\":`, `if player doesn't have permission \"a\" or \"b\":`). Проверяется через LuckPerms (мод или плагин) как для игроков, так и для групп (`group \"vip\" has permission \"...\"`). Поддерживаются также сокращения `doesn't have permission`, `hasn't permission` и артикль `has the permission`.",
      en: "A number 0–4 is the vanilla level (2 is operator). A string is a permission node, e.g. `scriptcraft.shop`. Quoted nodes support any placeholders and variables (`if loop-value-1 has permission \"alreadyhasrole.%loop-value-2%\":`) as well as chained `or` / `and` lists (`if player has permission \"role.rp\" or \"role.nonrp\":`, `if player doesn't have permission \"a\" or \"b\":`). Checked via LuckPerms (mod or plugin) for both players and groups (`group \"vip\" has permission \"...\"`). Contractions `doesn't have permission`, `hasn't permission`, and the optional article `has the permission` also work."
    },
    example: `# Проверка права игрока (LuckPerms или уровень OP 0-4)
if player has permission "scriptcraft.shop":
	send "&aДоступ к магазину открыт" to player
if player does not have permission 2:
	send "&cТребуется уровень оператора 2!" to player

# Проверка и переключение права у группы LuckPerms
if group "default" has permission "my.feature":
	remove permission "my.feature" from group "default"
else:
	add permission "my.feature" to group "default"`,
    since: "0.4.1", related: ["struct-command","cond-player","cond-group"]
  },
  {
    id: "cond-gamemode", category: "conditions",
    name: { ru: "Режим игры", en: "Game mode" },
    syntax: [
      "<target> is in creative",
      "<target> is in survival",
      "<target> is in adventure",
      "<target> is in spectator",
      "<target> is not in creative",
      "<target> is in gamemode <mode>"
    ],
    desc: {
      ru: "Проверяет игровой режим цели. Доступные режимы: `survival`, `creative`, `adventure`, `spectator`. Можно писать со словом `mode` (`is in creative mode`) или через `is in gamemode <режим>`. Если цель пуста — условие ложно.",
      en: "Checks the target's game mode. Modes: `survival`, `creative`, `adventure`, `spectator`. Optional `mode` word (`is in creative mode`) or `is in gamemode <mode>`. Empty target = false."
    },
    example: `# Разное поведение по режиму игры
if player is in creative:
	send "&bВы в творческом режиме" to player
else if player is not in spectator:
	heal player`,
    since: "0.2.0", related: ["cond-world","eff-gamemode","event-gamemode","cond-player"]
  },
  {
    id: "cond-world", category: "conditions",
    name: { ru: "Мир игрока", en: "Player's world" },
    syntax: [
      "<target> is in world <world>",
      "<target> is not in world <world>"
    ],
    desc: {
      ru: "Проверяет измерение (мир), в котором находится игрок. Короткие имена: `overworld`, `nether` / `the_nether`, `end` / `the_end`, либо полный id любого ванильного или модового измерения (`minecraft:overworld`, `twilightforest:twilight_forest`).",
      en: "Checks which dimension the player is in. Short names: `overworld`, `nether` / `the_nether`, `end` / `the_end`, or any full vanilla/modded dimension id (`minecraft:overworld`, `twilightforest:twilight_forest`)."
    },
    example: `# Запрет команды в Незере и Энде
if player is in world the_nether or player is in world the_end:
	send "&cЭту команду нельзя использовать в этом измерении!" to player
	stop`,
    since: "0.2.0", related: ["cond-gamemode","event-world-change","cond-player"]
  },
  {
    id: "ph-player", category: "expressions",
    name: { ru: "%player% — имя игрока", en: "%player% — player name" },
    syntax: ["%player%"],
    desc: {
      ru: "Имя игрока из контекста (вызвал команду / зашёл / вышел). Работает в тексте и в именах переменных: `{coins::%player%}`.",
      en: "Name of the context player (ran the command / joined / quit). Works in text and in variable names: `{coins::%player%}`."
    },
    example: `send "&aПривет, %player%!" to player
set {last_seen::%player%} to "online"`,
    since: "0.1.0", related: ["ph-uuid","target-player"]
  },
  {
    id: "ph-uuid", category: "expressions",
    name: { ru: "%uuid% — UUID игрока", en: "%uuid% — player UUID" },
    syntax: ["%uuid%"],
    desc: {
      ru: "UUID игрока из контекста — удобно для переменных, которые не должны теряться при смене ника.",
      en: "UUID of the context player — handy for variables that must survive a name change."
    },
    example: `# Привязка статистики к UUID (не сбросится при смене ника)
add 1 to {joins::%uuid%}
send "&7Твой UUID: %uuid%" to player`,
    since: "0.1.0", related: ["ph-player"]
  },
  {
    id: "ph-online", category: "expressions",
    name: { ru: "%online% — игроков онлайн", en: "%online% — players online" },
    syntax: ["%online%"],
    desc: {
      ru: "Сколько игроков сейчас на сервере.",
      en: "How many players are online."
    },
    example: `broadcast "&7%player% зашёл &8(онлайн: &a%online%&8)"
set scoreboard line 1 to "&7Онлайн: &f%online%" for player`,
    since: "0.1.0", related: []
  },
  {
    id: "ph-args", category: "expressions",
    name: { ru: "%args% — аргументы команды", en: "%args% — command arguments" },
    syntax: ["%args%"],
    desc: {
      ru: "Всё, что игрок написал после команды (`/hello мир` → `мир`), иначе пусто. Только в `command`. Внимание: игрок может написать что угодно.",
      en: "Everything typed after the command (`/hello world` → `world`), empty otherwise. Only inside `command`. Careful: players can type anything."
    },
    example: `command /announce:
	permission: 2
	broadcast "&6[Объявление] &f%args%"

command /healp:
	permission: 2
	heal "%args%"
	reply "Вылечен: %args%"`,
    since: "0.1.0", related: ["struct-command","target-named"]
  },
  {
    id: "ph-targeted", category: "expressions",
    name: { ru: "%targeted% — куда смотрит игрок", en: "%targeted% — what the player looks at" },
    syntax: [
      "%targeted%",
      "%targeted player [of <target>]%",
      "%targeted entity [of <target>]%",
      "%targeted block [of <target>]%"
    ],
    desc: {
      ru: "`%targeted%` и `%targeted player%` — имя игрока в прицеле. `%targeted entity%` — моб или другая сущность (id, или имя). `%targeted block%` — id блока и координаты. Никого и ничего — `<none>`. Луч до `targetedPlayerRange` блоков, сквозь блоки не идёт. Ближе побеждает: сущность или блок.",
      en: "`%targeted%` and `%targeted player%` are the name of the player in the crosshair. `%targeted entity%` is a mob or any other entity (its id, or its name). `%targeted block%` is the block id and coordinates. Nothing — `<none>`. The ray is `targetedPlayerRange` blocks and stops at blocks. The closer one wins: the entity or the block."
    },
    example: `command /inspect:
	send "&eИгрок: &f%targeted player%" to player
	send "&eСущность: &f%targeted entity%" to player
	send "&eБлок: &f%targeted block%" to player`,
    since: "0.1.2", related: ["target-targeted","cfg-targetedPlayerRange"]
  },
  {
    id: "ph-loop-player", category: "expressions",
    name: { ru: "%loop-player% — игрок цикла", en: "%loop-player% — loop player" },
    syntax: ["%loop-player%"],
    desc: {
      ru: "Имя текущего игрока внутри `loop <цель>:` (вне цикла — `<none>`).",
      en: "Name of the current player inside `loop <target>:` (`<none>` outside a loop)."
    },
    example: `loop all players:
	send "&eПривет, %loop-player%! &7Тебя позвал %player%" to loop-player`,
    since: "0.1.2", related: ["struct-loop","target-loop-player","ph-loop-index"]
  },
  {
    id: "ph-loop-index", category: "expressions",
    name: { ru: "%loop-index% и %loop-value%", en: "%loop-index% and %loop-value%" },
    syntax: [
      "%loop-index%",
      "%loop-value%"
    ],
    desc: {
      ru: "Внутри `loop {имя::*}:` и строки `list from`. `%loop-index%` — ключ (`minecraft:diamond`), `%loop-value%` — значение. Вне цикла — пусто.",
      en: "Inside `loop {name::*}:` and a `list from` row. `%loop-index%` is the key (`minecraft:diamond`), `%loop-value%` is the value. Empty outside the loop."
    },
    example: `# Вывод содержимого словаря ключ -> значение
loop {bag::%player%::*}:
	send "&f%loop-index% &8x&e%loop-value%" to player`,
    since: "0.3.8", related: ["struct-loop","expr-variable","screen-list"]
  },
  {
    id: "expr-variable", category: "expressions",
    name: { ru: "Переменные {имя}", en: "Variables {name}" },
    syntax: [
      "{<name>}",
      "{<name>::%player%}",
      "{<name>::*}",
      "\"%{<name>}%\""
    ],
    desc: {
      ru: "Постоянные переменные в `scriptcraft/variables/variables.json`. В условиях и эффектах пишется `{coins::%player%}`. В тексте в кавычках фигурные скобки остаются как есть: значение подставляется только из `%{coins::%player%}%`. Начиная с **v1.3.3**, вывод `{list::*}` (`send {list::*}` или `\"%{list::*}%\"`) печатает **перечень всех элементов через запятую** (для количества используйте `size of {list::*}`; в числовой арифметике `{list::*}` по-прежнему совместим с размером). `set {list::*}` нельзя. `add ... to {list::*}` добавляет элемент, `remove [all] ... from {list::*}` удаляет значение.",
      en: "Persistent variables in `scriptcraft/variables/variables.json`. Conditions and effects use `{coins::%player%}`. Inside quoted text the braces stay as written: the value is inserted only from `%{coins::%player%}%`. Since **v1.3.3**, printing `{list::*}` (`send {list::*}` or `\"%{list::*}%\"`) outputs **all elements separated by commas** (use `size of {list::*}` for the count; numeric math still treats `{list::*}` as its size for compatibility). `set {list::*}` is not allowed. `add ... to {list::*}` appends an element, `remove [all] ... from {list::*}` deletes values."
    },
    example: {
      ru: `# Обычные переменные и списки (сохраняются на диск)
set {coins::%player%} to 50
add 10 to {coins::%player%}
send "&eБаланс: %{coins::%player%}%" to player

# Списки: send {kit::*} печатает элементы, а size of — их количество
clear {kit::*}
add "Меч" to {kit::*}
add "Щит" to {kit::*}
send "&aСостав: &f%{kit::*}% &7(всего %size of {kit::*}%)" to player`,
      en: `# Persistent variables & lists (saved to disk)
set {coins::%player%} to 50
add 10 to {coins::%player%}
send "&eBalance: %{coins::%player%}%" to player

# Lists: send {kit::*} prints elements, while size of returns the count
clear {kit::*}
add "Sword" to {kit::*}
add "Shield" to {kit::*}
send "&aItems: &f%{kit::*}% &7(total: %size of {kit::*}%)" to player`
    },
    since: "0.1.0", related: ["expr-temp-variable","eff-set-var","cfg-variablesSaveIntervalSeconds"]
  },
  {
    id: "expr-temp-variable", category: "expressions",
    name: { ru: "Временные переменные {-имя}", en: "Temporary variables {-name}" },
    syntax: ["{-<name>}"],
    desc: {
      ru: "Имя начинается с `-`: живут только в памяти и стираются при старте/остановке сервера (если `enableTemporaryVariables = true`).",
      en: "Name starts with `-`: kept in memory only, wiped on server start/stop (when `enableTemporaryVariables = true`)."
    },
    example: `# Временные переменные (очищаются при перезапуске сервера)
set {-cooldown::%player%} to true
set {-arena_hp::%player%} to 20
send "&7Временное HP: %{-arena_hp::%player%}%" to player`,
    since: "0.1.0", related: ["expr-variable","cfg-enableTemporaryVariables"]
  },
  {
    id: "expr-values", category: "expressions",
    name: { ru: "Значения: числа, текст, true/false", en: "Values: numbers, text, true/false" },
    syntax: [
      "123",
      "-4.5",
      "\"text\"",
      "true",
      "false"
    ],
    desc: {
      ru: "Цифры без кавычек — число, `true`/`false` — логическое значение, слово без кавычек — текст, текст с пробелами — в кавычках (`\\\"` внутри — кавычка). Запятые вне кавычек считаются пробелами.",
      en: "Unquoted digits are numbers, `true`/`false` are booleans, an unquoted word is text, text with spaces must be quoted (`\\\"` inside is a quote). Commas outside quotes count as spaces."
    },
    example: `set {level} to 5
set {multiplier} to 1.25
set {motd} to "Добро пожаловать!"
set {vip::%player%} to true`,
    since: "0.1.0", related: ["eff-set-var"]
  },
  {
    id: "expr-colors", category: "expressions",
    name: { ru: "Цвета &a, &l ...", en: "Colours &a, &l ..." },
    syntax: [
      "&0-&9",
      "&a-&f",
      "&k-&o",
      "&r"
    ],
    desc: {
      ru: "Цветовые коды и форматирование в стиле Bukkit работают в чате, титрах, скорборде, именах предметов, HUD и GUI. В Studio попробуйте `&a&kABC&r OK` — меняются только символы ABC. В редакторе кода включите подсветку строк в кавычках:\n• Цвета: `&0` чёрный, `&1` тёмно-синий, `&2` тёмно-зелёный, `&3` бирюзовый, `&4` тёмно-красный, `&5` фиолетовый, `&6` золотой, `&7` серый, `&8` тёмно-серый, `&9` синий, `&a` зелёный, `&b` голубой, `&c` красный, `&d` розовый, `&e` жёлтый, `&f` белый.\n• Форматирование: `&l` жирный, `&o` курсив, `&n` подчёркнутый, `&m` зачёркнутый, `&k` бегущие символы, `&r` сброс стиля.",
      en: "Bukkit-style colour and formatting codes work in chat, titles, scoreboards, item names, HUD and GUI. Try `&a&kABC&r OK` in Studio. Only ABC changes. Enable quoted string colors in the code editor:\n• Colours: `&0` black, `&1` dark blue, `&2` dark green, `&3` dark aqua, `&4` dark red, `&5` dark purple, `&6` gold, `&7` gray, `&8` dark gray, `&9` blue, `&a` green, `&b` aqua, `&c` red, `&d` light purple, `&e` yellow, `&f` white.\n• Formatting: `&l` bold, `&o` italic, `&n` underline, `&m` strikethrough, `&k` obfuscated, `&r` reset."
    },
    example: `send "&6&lМАГАЗИН &r&7— &aоткрыт! &e&nНажми /shop" to player
send "&c&mСтарая цена: 100 &r&aНовая: 50" to player`,
    since: "0.1.0", related: ["eff-send"]
  },
  {
    id: "expr-property", category: "expressions",
    name: { ru: "Свойства игрока", en: "Player properties" },
    syntax: [
      "health of <target>",
      "max health of <target>",
      "food level of <target>",
      "hunger of <target>",
      "saturation of <target>",
      "level of <target>",
      "xp level of <target>",
      "experience of <target>",
      "air of <target>",
      "oxygen of <target>",
      "max air of <target>",
      "absorption of <target>",
      "walk speed of <target>",
      "fly speed of <target>",
      "flying speed of <target>",
      "ping of <target>",
      "x of <target>",
      "y of <target>",
      "z of <target>",
      "yaw of <target>",
      "pitch of <target>",
      "gamemode of <target>",
      "game mode of <target>",
      "world of <target>",
      "name of <target>",
      "uuid of <target>",
      "tool of <target>",
      "held item of <target>",
      "number of all players",
      "add <N> to <numeric_prop> of <target>  |  add <N> to <target>'s <numeric_prop>",
      "remove|subtract <N> from <numeric_prop> of <target>  |  remove|subtract <N> from <target>'s <numeric_prop>",
      "increase|decrease|multiply|divide <numeric_prop> of <target> by <N>",
      "set <numeric_prop> of <target> to <N>  |  reset <numeric_prop> of <target>"
    ],
    desc: {
      ru: "Значение свойства первого игрока или сущности цели (нет цели — `<none>` / условие ложно). Пишется в `if`, в `set {переменная} to ...` и в `add ... to {переменная}`, а также в конце эффектов вроде `heal player by health of player`.\n• **Прямая арифметика над ВСЕМИ числовыми свойствами (v1.5.8):** к любому изменяемому числовому свойству (`health`, `max health`, `food`/`hunger`, `saturation`, `level`/`xp level`, `xp`/`experience`, `air`/`oxygen`, `absorption`, `walk speed`, `fly speed`, `fire ticks`, `fall distance`, `x`, `y`, `z`, `yaw`, `pitch`, `body yaw`, `head yaw`, `scale`, `visual scale`, `reach`, `step height`, `gravity`, `armor`, `attack damage`, `selected slot`, `hotbar slot`) теперь можно напрямую прибавлять, вычитать, умножать, делить, задавать и сбрасывать: `add 20 to max health of player`, `remove 4 from player's max health`, `increase walk speed of player by 0.05`, `multiply max health of player by 2`, `add 5 to y of player`, `reset max health of player` (поддерживаются также мобы/сущности для общих свойств вроде `health`, `max health`, `absorption`, `x`/`y`/`z`, `scale`, `armor`).\n• `gamemode` — текст `survival`/`creative`/`adventure`/`spectator`. `held item` — id предмета в руке или `minecraft:air`. `number of all players` — сколько игроков онлайн (то же, что `number of online players`).",
      en: "The property of the first player or entity of the target (no match — `<none>` / false condition). Use it in `if`, `set {variable} to ...`, `add ... to {variable}`, and inside effects such as `heal player by health of player`.\n• **Direct arithmetic on ALL numeric properties (v1.5.8):** any mutable numeric property (`health`, `max health`, `food`/`hunger`, `saturation`, `level`/`xp level`, `xp`/`experience`, `air`/`oxygen`, `absorption`, `walk speed`, `fly speed`, `fire ticks`, `fall distance`, `x`, `y`, `z`, `yaw`, `pitch`, `body yaw`, `head yaw`, `scale`, `visual scale`, `reach`, `step height`, `gravity`, `armor`, `attack damage`, `selected slot`, `hotbar slot`) now supports direct `add ... to`, `remove|subtract ... from`, `increase|decrease|multiply|divide ... by`, `set ... to`, and `reset` (in both `<prop> of <target>` and `<target>'s <prop>` forms, including mobs/entities for shared properties such as `health`, `max health`, `absorption`, `x`/`y`/`z`, `scale`, `armor`).\n• `gamemode` is `survival`/`creative`/`adventure`/`spectator`. `held item` is the held item ID or `minecraft:air`. `number of all players` is the online player count (same as `number of online players`)."
    },
    example: {
      ru: `# Чтение и прямая арифметика свойств игрока и сущностей
set {-hp} to health of player
set {-world} to world of player
set {-gm} to gamemode of player
send "&7Мир: &f%{-world}% &7| Режим: &e%{-gm}% &7| HP: &c%{-hp}%" to player

# Прибавление, вычитание, умножение и сброс числовых свойств напрямую!
add 20 to max health of player
add 20 to player's health
add 0.05 to walk speed of player
remove 4 from food of player
add 5 to y of player
multiply max health of player by 1.5
reset walk speed of player

if health of player < max health of player:
	heal player by 4

if number of all players >= 5:
	broadcast "&aНа сервере уже достаточно игроков для старта!"`,
      en: `# Reading and direct arithmetic on player & entity properties
set {-hp} to health of player
set {-world} to world of player
set {-gm} to gamemode of player
send "&7World: &f%{-world}% &7| Mode: &e%{-gm}% &7| HP: &c%{-hp}%" to player

# Add, subtract, multiply, and reset numeric properties directly!
add 20 to max health of player
add 20 to player's health
add 0.05 to walk speed of player
remove 4 from food of player
add 5 to y of player
multiply max health of player by 1.5
reset walk speed of player

if health of player < max health of player:
	heal player by 4

if number of all players >= 5:
	broadcast "&aEnough players are online to start!"`
    },
    since: "0.2.0", related: ["eff-set-health","cond-compare","ph-online","expr-random","expr-location"]
  },
  {
    id: "expr-lp", category: "expressions",
    name: { ru: "Данные LuckPerms", en: "LuckPerms data" },
    syntax: [
      "prefix of <target>",
      "suffix of <target>",
      "group of <target>",
      "groups of <target>",
      "meta <key> of <target>",
      "%prefix%",
      "%suffix%",
      "%group%",
      "%groups%",
      "%prefix of player%"
    ],
    desc: {
      ru: "Читает LuckPerms: префикс, суффикс, основную группу, список групп через запятую, meta по ключу. Работает в `set`, `if`, аргументе функции и в тексте. `%prefix%`, `%suffix%`, `%group%`, `%groups%` — игрок из контекста. `%prefix of player%` тоже он. Внутри функции `prefix of who` — параметр, а `%prefix%` остаётся вызвавшим, если параметра с именем `prefix` нет. Параметр или переменная `prefix` перекрывает `%prefix%`. Нет LuckPerms или значения — `<none>`.",
      en: "Reads LuckPerms: prefix, suffix, primary group, a comma-separated group list, meta by key. Works in `set`, `if`, a function argument and in text. `%prefix%`, `%suffix%`, `%group%`, `%groups%` are the context player. `%prefix of player%` is that player too. Inside a function, `prefix of who` is the parameter, while `%prefix%` stays the caller unless a parameter named `prefix` exists. A parameter or variable named `prefix` shadows `%prefix%`. No LuckPerms or no value — `<none>`."
    },
    example: `# Вывод префикса, группы и meta LuckPerms
send "%prefix%%player%%suffix%" to player
set {-rank} to group of player
set {-all} to groups of player
send "&7Основная: &e%{-rank}% &7| Все: &f%{-all}%" to player

if meta "color" of player is "gold":
	send "&6У вас золотая тема!" to player`,
    since: "0.4.5", related: ["eff-lp-prefix","eff-lp-group","cond-group","ph-player"]
  },
  {
    id: "expr-item-nbt", category: "nbt",
    name: { ru: "NBT предметов", en: "Item NBT" },
    syntax: [
      "nbt from items in player's inventory",
      "nbt of player's inventory",
      "%nbt from items in player's inventory%",
      "%nbt of slot <slot> of player%",
      "%nbt <path> of slot <slot> of player%"
    ],
    desc: {
      ru: "Весь инвентарь — SNBT-список непустых слотов с полем `Slot`. Пустой инвентарь — `[]`. Один слот — SNBT предмета, пустой слот — `<none>`. Путь читает тег предмета, как `%nbt CustomName of targeted entity%`. Слот — число, `hotbar 1` или выражение. В тексте: `%nbt from items in player's inventory%`, `%nbt of items in player's inventory%`, `%nbt of player's inventory%`, `%nbt of slot 0 of player%`, `%nbt Damage of slot 0 of player's inventory%`. В функции `nbt of slot 0 of who` читает параметр.",
      en: "The whole inventory is an SNBT list of non-empty stacks with a `Slot` field. An empty inventory is `[]`. One slot is the item SNBT, an empty slot is `<none>`. A path reads the item tag, like `%nbt CustomName of targeted entity%`. The slot is a number, `hotbar 1` or an expression. In text: `%nbt from items in player's inventory%`, `%nbt of items in player's inventory%`, `%nbt of player's inventory%`, `%nbt of slot 0 of player%`, `%nbt Damage of slot 0 of player's inventory%`. Inside a function, `nbt of slot 0 of who` reads the parameter."
    },
    example: `# Чтение NBT всего инвентаря и конкретного слота
send "%nbt from items in player's inventory%" to player
set {-tag} to nbt of slot 0 of player
send "&7Прочность слота 0: %nbt Damage of slot 0 of player%" to player`,
    since: "0.4.5", related: ["eff-nbt","eff-set-slot","eff-give-item"]
  },
  {
    id: "expr-location", category: "expressions",
    name: { ru: "Локация, локальный вектор ^^^ и in front of", en: "Location, Local ^^^ Vector & in front of" },
    syntax: [
      "location(<x>, <y>, <z>[, world \"<world>\"][, <yaw>, <pitch>])",
      "player's location  |  location of <target>",
      "<location> ~~vector(<dx>, <dy>, <dz>)  |  ~~vector(<dx>, <dy>, <dz>)",
      "<location> ^^^vector(<side>, <up>, <forward>)  |  ^^^vector(<side>, <up>, <forward>)",
      "[eye] location in front of|behind <target|location> [distance|by <N> [blocks]]",
      "in front of|behind <target|location> [distance <N>]",
      "vector(<x>, <y>, <z>)",
      "spawn of <target>  |  world spawn  |  %location%"
    ],
    desc: {
      ru: "Мир, координаты и углы поворота (`yaw`, `pitch`).\n• **Мировое смещение `~~vector(dx, dy, dz)`** (или `~vector(...)`, `+ vector(...)`): смещает точку по мировым осям X/Y/Z.\n• **Локальный вектор взгляда `^^^vector(вбок, вверх, вперёд)` (v1.3.2)**: полный аналог ванильных `^ ^ ^` в Minecraft! Первая координата — влево/вправо (`+` влево, `-` вправо), вторая — перпендикулярно вверх/вниз, третья — вперёд по направлению взгляда (`yaw`/`pitch`). Работает корректно во всех направлениях (`north`, `south`, `east`, `west`, вверх и вниз) везде, где принимается локация.\n• **Пресет `in front of <цель> [distance N]` / `behind <цель> [distance N]` (v1.3.2)**: мгновенно вычисляет точку перед взглядом (по умолчанию `1.5` блока, уровень глаз) или позади игрока/сущности. Работает и как выражение (`set {_p} to in front of player distance 2`), и напрямую в `create world screen`, `teleport`, `spawn entity`, `spawn geo entity`, `spawn npc`, `spawn particle`, `spawn colored light`, `create hologram`, `set block`, `play sound`!",
      en: "A world, coordinates, and rotation (`yaw`, `pitch`).\n• **World-space offset `~~vector(dx, dy, dz)`** (or `~vector(...)`, `+ vector(...)`): shifts a location along global X/Y/Z axes.\n• **Local look-relative vector `^^^vector(side, up, forward)` (v1.3.2)**: exact analogue of vanilla Minecraft `^ ^ ^` coordinates! First axis is left/right (`+` left, `-` right), second is local up/down, third is forward along the entity's look direction (`yaw`/`pitch`). Works identically in all cardinal directions and pitches everywhere a location is accepted.\n• **Universal preset `in front of <target> [distance N]` / `behind <target> [distance N]` (v1.3.2)**: computes a point in front of the target's gaze (default `1.5` blocks at eye height) or behind them. Works both as an expression (`set {_p} to in front of player distance 2`) and directly inside `create world screen`, `teleport`, `spawn entity`, `spawn geo entity`, `spawn npc`, `spawn particle`, `spawn colored light`, `create hologram`, `set block`, and `play sound`!"
    },
    example: {
      ru: `# 1. Локальный вектор взгляда ^^^vector(вбок, вверх, вперёд) — работает в любую сторону!
set {_menu} to eye location of player ^^^vector(0, 0, 1.5)
spawn particle flame at player ^^^vector(-0.5, 1.2, 2.0) count 15 speed 0.01

# 2. Пресет in front of / behind + facing (v1.3.2)
create world screen "hud_3d" in front of player distance 1.8 facing player size 2x1.2:
	text "&bПанель перед глазами!" at 0 0 anchor center shadow

spawn entity zombie in front of player distance 4 facing player
spawn colored light torch_1 in front of player distance 2 color #FFAA33 radius 10
teleport player behind targeted entity distance 1.5 facing targeted entity`,
      en: `# 1. Local look-relative vector ^^^vector(side, up, forward) — works in every direction!
set {_menu} to eye location of player ^^^vector(0, 0, 1.5)
spawn particle flame at player ^^^vector(-0.5, 1.2, 2.0) count 15 speed 0.01

# 2. Universal in front of / behind + facing presets (v1.3.2)
create world screen "hud_3d" in front of player distance 1.8 facing player size 2x1.2:
	text "&bPanel right in front of you!" at 0 0 anchor center shadow

spawn entity zombie in front of player distance 4 facing player
spawn colored light torch_1 in front of player distance 2 color #FFAA33 radius 10
teleport player behind targeted entity distance 1.5 facing targeted entity`
    },
    since: "0.3.10", related: ["eff-teleport","screen-world-3d","eff-colored-light","eff-spawn-entity","eff-particle"]
  },
  {
    id: "expr-tool", category: "expressions",
    name: { ru: "Предмет в руке", en: "Held item" },
    syntax: [
      "player's tool",
      "tool of <target>",
      "held item of <target>",
      "%tool%"
    ],
    desc: {
      ru: "Id предмета в руке (`minecraft:air`, если пусто). `player` и `loop-player` в значении — имя игрока, не предмет. В тексте `%tool%` берётся у игрока из контекста.",
      en: "The id of the held item (`minecraft:air` if empty). As a value, `player` and `loop-player` are the player's name, not an item. In text, `%tool%` uses the context player."
    },
    example: `# Проверка и сохранение предмета в руке
send "&7У тебя в руке: &e%tool%" to player
add player's tool to {tools::%player%::*}
give player player's tool`,
    since: "0.3.10", related: ["expr-location","eff-give-item","eff-add-var"]
  },
  {
    id: "expr-targeted-block", category: "expressions",
    name: { ru: "Блок в прицеле", en: "Targeted block" },
    syntax: [
      "targeted block",
      "location of targeted block",
      "targeted location"
    ],
    desc: {
      ru: "`targeted block` — id блока в прицеле. `location of targeted block` и `targeted location` — точка, куда смотрит игрок.",
      en: "`targeted block` is the block id in the crosshair. `location of targeted block` and `targeted location` are the point the player is looking at."
    },
    example: `# Телепорт на блок в прицеле и запись его id
add targeted block to {seen::%player%::*}
teleport player to location of targeted block ~~vector(0, 1, 0)`,
    since: "0.3.10", related: ["expr-targeted-entity","expr-targeted-player","expr-location","target-targeted"]
  },
  {
    id: "expr-targeted-entity", category: "expressions",
    name: { ru: "Сущность в прицеле", en: "Targeted entity" },
    syntax: [
      "targeted entity",
      "location of targeted entity"
    ],
    desc: {
      ru: "`targeted entity` — id типа моба в прицеле. `location of targeted entity` — его точка.",
      en: "`targeted entity` is the type id of the mob in the crosshair. `location of targeted entity` is its point."
    },
    example: `# Проверка типа сущности в прицеле и спавн частиц на ней
set {-mob} to targeted entity
send "&7Вы смотрите на: &e%{-mob}%" to player
spawn particle heart at location of targeted entity count 10`,
    since: "0.3.10", related: ["expr-targeted-block","expr-targeted-player","ph-targeted"]
  },
  {
    id: "expr-targeted-player", category: "expressions",
    name: { ru: "Игрок в прицеле", en: "Targeted player" },
    syntax: [
      "targeted player",
      "location of targeted player"
    ],
    desc: {
      ru: "`targeted player` — имя игрока в прицеле. `location of targeted player` — его точка.",
      en: "`targeted player` is the name of the player in the crosshair. `location of targeted player` is their point."
    },
    example: `# Информация об игроке в прицеле и телепорт к нему
set {-who} to targeted player
send "&aВы смотрите на: &f%{-who}%" to player
teleport player to location of targeted player`,
    since: "0.3.10", related: ["expr-targeted-block","expr-targeted-entity","ph-targeted","target-targeted"]
  },
  {
    id: "expr-random", category: "expressions",
    name: { ru: "Случайное число", en: "Random number" },
    syntax: [
      "random integer between <A> and <B>",
      "random int between <A> and <B>",
      "random number between <A> and <B>"
    ],
    desc: {
      ru: "`integer` — целое от меньшего к большему, включительно. `number` — дробное в том же промежутке. Границы могут быть выражениями (`health of player`).",
      en: "`integer` is a whole number from the lower bound to the upper, inclusive. `number` is a fraction in the same range. The bounds may be expressions (`health of player`)."
    },
    example: `# Бросок кубика (целое число от 1 до 6 включительно)
set {-roll} to random integer between 1 and 6
if {-roll} is 6:
	give player diamond 1
	send "&6Выпала шестёрка! +1 алмаз" to player

# Случайное дробное число (например, для громкости или множителя)
set {-pitch} to random number between 0.8 and 1.4
play sound entity.experience_orb.pickup to player with volume 1 pitch {-pitch}`,
    since: "0.2.0", related: ["expr-property","struct-chance","eff-xp","eff-give-levels"]
  },
  {
    id: "expr-script", category: "expressions",
    name: { ru: "Имя скрипта", en: "Script name" },
    syntax: [
      "script",
      "%script%"
    ],
    desc: {
      ru: "Имя файла, чей код сейчас выполняется, без пути и без .sc. Пустая строка у эффект-команды в чате. Работает в тексте, в set и в условии.",
      en: "The file whose code is running, without the path and without .sc. Empty for a chat effect command. Works in text, in set and in a condition."
    },
    example: `send "&7Выполнено из скрипта: &e%script%" to player
set {-source} to script`,
    since: "0.3.4", related: ["struct-command","expr-argument"]
  },
  {
    id: "expr-argument", category: "expressions",
    name: { ru: "Аргумент команды", en: "Command argument" },
    syntax: [
      "arg-1",
      "argument 1",
      "%arg-1%",
      "player-argument",
      "text-argument",
      "integer-argument",
      "number-argument",
      "boolean-argument",
      "date-argument",
      "world-argument",
      "item-argument",
      "offline player-argument"
    ],
    desc: {
      ru: "Значение аргумента текущей команды. arg-1 — первый, argument 2 — второй. player-argument и остальные — первый аргумент этого типа. Число остаётся числом, true/false — логическим значением, игрок — его именем (heal arg-1 лечит этого игрока). date понимает today, tomorrow, yesterday и ГГГГ-ММ-ДД. Нет аргумента — <none>.",
      en: "A value of the current command. arg-1 is the first, argument 2 is the second. player-argument and the other type forms are the first argument of that type. A number stays a number, true/false stays a boolean, a player is their name (heal arg-1 heals that player). date accepts today, tomorrow, yesterday and YYYY-MM-DD. A missing argument is <none>."
    },
    example: `command /pay <player> <integer> [text]:
	permission: 0
	aliases: payme
	if arg-1 is not set or arg-2 is not set:
		send "&eИспользование: /pay <игрок> <сумма> [комментарий]" to player
		stop
	remove arg-2 from {coins::%player%}
	add arg-2 to {coins::%arg-1%}
	send "&aПереведено %arg-2% монет игроку %arg-1%" to player
	if arg-3 is set:
		send "&e%player% перевёл вам %arg-2% монет: &f%arg-3%" to arg-1`,
    since: "0.3.4", related: ["struct-command","expr-script","ph-args"]
  },
  {
    id: "ph-event", category: "expressions",
    name: { ru: "Плейсхолдеры событий", en: "Event placeholders" },
    syntax: [
      "%message%",
      "%block%",
      "%item%",
      "%x%",
      "%y%",
      "%z%",
      "%attacker%",
      "%cause%",
      "%damage%",
      "%world%",
      "%from%",
      "%gamemode%"
    ],
    desc: {
      ru: "Контекстные плейсхолдеры событий:\n• `on chat`: `%message%` (и выражение `message`).\n• `on break`, `on place`, `on right click`, `on left click`: `%block%`, `%x%`, `%y%`, `%z%` (плюс `%clicked_entity%`, `%clicked_player%` в `on right click`).\n• `on drop`, `on pickup`, `on consume`, `on fish`, `on item break`: `%item%`.\n• `on receive`, `on craft`: `%item%`, `%amount%`.\n• `on death`, `on damage`, `on kill`, `on attack`: `%attacker%`, `%victim%`, `%cause%`, `%damage%`.\n• `on shoot`, `on projectile hit`: `%projectile%`, `%victim%`, `%block%`, `%x%`, `%y%`, `%z%`.\n• `on world change`: `%from%`, `%world%`.\n• `on gamemode change`: `%from%`, `%gamemode%`.\n• `on key`: `%key%`, `%screen%`. `on open`: `%menu%`. `on gui change`: `%element%`, `%value%`, `%screen%`.\n• `on sneak` / `on sprint`: `%sneaking%` / `%sprinting%`. `on command`: `%command%`, `%args%`.",
      en: "Context-specific event placeholders:\n• `on chat`: `%message%` (and `message` expression).\n• `on break`, `on place`, `on right click`, `on left click`: `%block%`, `%x%`, `%y%`, `%z%` (plus `%clicked_entity%`, `%clicked_player%` in `on right click`).\n• `on drop`, `on pickup`, `on consume`, `on fish`, `on item break`: `%item%`.\n• `on receive`, `on craft`: `%item%`, `%amount%`.\n• `on death`, `on damage`, `on kill`, `on attack`: `%attacker%`, `%victim%`, `%cause%`, `%damage%`.\n• `on shoot`, `on projectile hit`: `%projectile%`, `%victim%`, `%block%`, `%x%`, `%y%`, `%z%`.\n• `on world change`: `%from%`, `%world%`.\n• `on gamemode change`: `%from%`, `%gamemode%`.\n• `on key`: `%key%`, `%screen%`. `on open`: `%menu%`. `on gui change`: `%element%`, `%value%`, `%screen%`.\n• `on sneak` / `on sprint`: `%sneaking%` / `%sprinting%`. `on command`: `%command%`, `%args%`."
    },
    example: `on chat:
	log "[CHAT] %player%: %message%"

on break:
	send "&7Сломан %block% на %x% %y% %z%" to player

on kill:
	send "&aУбит %victim% (причина: %cause%)" to player`,
    since: "0.2.0", related: ["event-chat","event-break","event-place","event-right-click","event-left-click","event-drop","event-pickup","event-damage","event-death","event-world-change","event-gamemode"]
  },
  {
    id: "target-player", category: "targets",
    name: { ru: "player — игрок из контекста", en: "player — context player" },
    syntax: [
      "player",
      "%player%"
    ],
    desc: {
      ru: "Тот, кто вызвал команду / зашёл / написал эффект-команду. Из консоли — ошибка «действие требует игрока».",
      en: "Whoever ran the command / joined / typed the effect command. From the console it is an error (“requires a player”)."
    },
    example: `# Игрок, вызвавший событие или команду
command /me_heal:
	heal player
	feed player
	send "&aВы полностью восстановлены, %player%!" to player`,
    since: "0.1.0", related: ["ph-player"]
  },
  {
    id: "target-named", category: "targets",
    name: { ru: "Игрок по имени", en: "Player by name" },
    syntax: [
      "\"<name>\"",
      "{<variable>}",
      "\"%args%\"",
      "<name>"
    ],
    desc: {
      ru: "Игрок онлайн с таким именем. Если его нет в сети — пустая цель (действие ничего не делает). Селекторы внутри текста не разбираются: `\"%args%\"` = `@a` не выберет всех.",
      en: "The online player with that name. If they are offline the target is empty (the action does nothing). Selectors inside text are not parsed: `\"%args%\"` = `@a` does not select everyone."
    },
    example: `# Обращение к игроку по имени или переменной
command /poke <text>:
	send action bar "&eВас позвал %player%!" to arg-1
	play sound entity.experience_orb.pickup to arg-1

# Игрок из переменной
set {-friend} to "Steve"
send "&aПривет!" to {-friend}`,
    since: "0.1.2", related: ["ph-args"]
  },
  {
    id: "target-all", category: "targets",
    name: { ru: "Все игроки", en: "All players" },
    syntax: [
      "all players",
      "@a"
    ],
    desc: {
      ru: "Все игроки онлайн.",
      en: "Every online player."
    },
    example: `# Действие для всех игроков на сервере
command /event_start:
	permission: 2
	send title "&6Событие началось!" with subtitle "&eУдачи всем" to all players
	play sound entity.ender_dragon.growl to all players with volume 0.5
	give all players bread 8`,
    since: "0.1.2", related: ["target-selector","struct-loop"]
  },
  {
    id: "target-targeted", category: "targets",
    name: { ru: "Игрок, на которого смотрят", en: "Targeted player" },
    syntax: [
      "targeted player",
      "targeted player of <target>",
      "target of <target>"
    ],
    desc: {
      ru: "Игрок, на которого смотрит `player` (или игроки другой цели): луч из глаз до `targetedPlayerRange` блоков, сквозь блоки не видит, наблюдатели не считаются. Никого — пустая цель.",
      en: "The player `player` (or each player of another target) is looking at: a ray from the eyes up to `targetedPlayerRange` blocks, blocked by blocks, spectators ignored. Nobody — empty target."
    },
    example: `# Воздействие на игрока в прицеле
command /freeze:
	permission: 2
	if targeted player is not set:
		send "&cНаведите прицел на игрока!" to player
		stop
	give targeted player effect slowness for 10 seconds level 10
	send title "&bВы заморожены!" to targeted player
	send "&aЗаморожен игрок: %targeted%" to player`,
    since: "0.1.2", related: ["ph-targeted","cond-target-set","cfg-targetedPlayerRange"]
  },
  {
    id: "target-radius", category: "targets",
    name: { ru: "Универсальный радиус (игроки, сущности, мобы, блоки)", en: "Universal Radius (Players, Entities, Mobs & Blocks)" },
    syntax: [
      "[other] players in radius <N> of <player|block|event-block|targeted block|entity|location|{var}>",
      "[other] entities|mobs|living entities|items in radius <N> of <center>",
      "set block[s] in radius <N> of <center> to <block> [replacing <filter>] [sphere|cube|hollow]",
      "break block[s] in radius <N> of <center> [matching <filter>] [naturally] [sphere|cube]",
      "loop blocks in radius <N> of <center> [sphere|cube]:   |   loop mobs|entities in radius <N> of <center>:"
    ],
    desc: {
      ru: "Универсальный селектор `in radius <N> of <центр>` (и синоним `within <N> [blocks] of|around <центр>`) работает **не только с игроками**, но и с **сущностями** (`entities`, `mobs`, `living entities`, `items`) и **блоками** (`set block[s] in radius`, `break block[s] in radius`, `loop blocks in radius`). В **v1.4.4** для блоков используется точное дробное расстояние до ближайшей грани куба блока от фактических координат центра — дробные радиусы вроде `0.95` или `1.25` работают честно без округления до целых! В качестве `<центра>` можно передавать **любую цель или локацию**: `player`, `block` / `event-block` (сломанный/кликнутый блок события), `targeted block`, `loop-block`, `loop-location`, `victim`, `attacker`, `targeted entity`, `location of ...`, `{_loc}` или смещённую `location of block ~~ vector(0, -1, 0)`!",
      en: "The universal `in radius <N> of <center>` selector (and alias `within <N> [blocks] of|around <center>`) works for **players**, **entities** (`entities`, `mobs`, `living entities`, `items`), and **blocks** (`set block[s] in radius`, `break block[s] in radius`, `loop blocks in radius`). In **v1.4.4**, block radius checks measure the exact fractional distance from the center coordinates to each block's nearest face (AABB), so fractional radii like `0.95` or `1.25` work accurately without integer truncation! The `<center>` can be **any target or location**: `player`, `block` / `event-block` (broken/clicked event block), `targeted block`, `loop-block`, `loop-location`, `victim`, `attacker`, `targeted entity`, `location of ...`, `{_loc}`, or an offset `location of block ~~ vector(0, -1, 0)`!"
    },
    example: {
      ru: `# Кирка-разрушитель 3x3 вокруг сломанного блока + урон мобам рядом
on block break:
	if player is holding "testyp:pickaxe_deletor":
		set block in radius 2 of block to air cube
		damage mobs in radius 5 of event-block by 6

# Перебор блоков и мобов в радиусе
command /scan:
	loop blocks in radius 3 of player:
		if "%loop-block%" is "minecraft:diamond_ore":
			spawn particle flame at loop-location count 4
	loop mobs in radius 10 of player:
		ignite loop-entity for 4 seconds`,
      en: `# 3x3 Destroyer Pickaxe around the broken event-block + AoE mob damage
on block break:
	if player is holding "testyp:pickaxe_deletor":
		set block in radius 2 of block to air cube
		damage mobs in radius 5 of event-block by 6

# Loop over blocks and mobs in radius
command /scan:
	loop blocks in radius 3 of player:
		if "%loop-block%" is "minecraft:diamond_ore":
			spawn particle flame at loop-location count 4
	loop mobs in radius 10 of player:
		ignite loop-entity for 4 seconds`
    },
    since: "0.1.2", related: ["target-selector","struct-loop"]
  },
  {
    id: "target-selector", category: "targets",
    name: { ru: "Ванильные селекторы", en: "Vanilla selectors" },
    syntax: [
      "@p",
      "@r",
      "@s",
      "@a[<args>]",
      "@p[...]",
      "@r[...]",
      "@s[...]"
    ],
    desc: {
      ru: "Разбираются самим Minecraft, от лица игрока из контекста (из консоли — от сервера) с уровнем прав 2. `@p` от игрока — он сам (как в ванилле), `@r` — случайный, `@s` — сам игрок. Аргументы как в командах: `distance=..10`, `limit=2`, `gamemode=survival`, `name=...`. `@e` не поддерживается — только игроки. Пробелов внутри `[...]` лучше не ставить.",
      en: "Parsed by Minecraft itself, as the context player (the server from the console) with permission level 2. `@p` from a player is that player (vanilla behaviour), `@r` is random, `@s` is the player. Arguments as in commands: `distance=..10`, `limit=2`, `gamemode=survival`, `name=...`. `@e` is not supported — players only. Avoid spaces inside `[...]`."
    },
    example: `# Ванильные селекторы с фильтрами
give @a[distance=..15,gamemode=survival] effect regeneration for 10 seconds
give 50 xp to @r
teleport @a[distance=..5] to 0 100 0`,
    since: "0.1.2", related: ["target-all","target-radius"]
  },
  {
    id: "target-loop-player", category: "targets",
    name: { ru: "loop-player — игрок цикла", en: "loop-player" },
    syntax: ["loop-player"],
    desc: {
      ru: "Текущий игрок внутри `loop <цель>:`. Вне цикла — пустая цель.",
      en: "The current player inside `loop <target>:`. Empty outside a loop."
    },
    example: `# Индивидуальные действия для каждого игрока в цикле
command /payday:
	permission: 2
	loop all players:
		add 50 to {coins::%loop-player%}
		send "&aЗарплата: +50 монет! Баланс: %{coins::%loop-player%}%" to loop-player`,
    since: "0.1.2", related: ["struct-loop","ph-loop-player"]
  },
  {
    id: "screen-text", category: "screen",
    name: { ru: "Текст на экране", en: "Screen text" },
    syntax: [
      "text \"<text>\" [at <X> <Y>] [anchor <point>] [color #RRGGBB] [font \"<name>\"] [font_size <px>] [align left|center|right] [valign top|middle|bottom] [wrap <px>] [shadow]",
      "text \"<text>\" run \"/<command>\"",
      "text \"<text>\" run <Function>(<args>)",
      "text \"<text>\" close"
    ],
    desc: {
      ru: "Надпись. `color` — `#RRGGBB` или `#AARRGGBB`, `shadow` — с тенью, `font` — ванильный или загруженный `.ttf`/`.otf` шрифт, `font_size` (`6..72`) — размер шрифта в пикселях, `align`/`valign` — выравнивание текста, `wrap` — ширина переноса строк. Плейсхолдеры и `{переменные}` подставляются при открытии. `run` (команда `\"/cmd\"` или функция `MyFunc(player)`), `function MyFunc(player)` или `close` делают хитбокс: ЛКМ по тексту (или по `size`, если задан) выполняет действие и закрывает экран. На HUD клика нет.",
      en: "A label. `color` is `#RRGGBB` or `#AARRGGBB`, `shadow` adds a shadow, `font` selects a vanilla or custom `.ttf`/`.otf` font, `font_size` (`6..72`) sets crisp pixel font size, `align`/`valign` align text inside the box, and `wrap` sets line-wrap width. Placeholders and `{variables}` are filled in when opening. `run` (a `\"/cmd\"` command or a `MyFunc(player)` function call), `function MyFunc(player)` or `close` adds a hitbox: left click on the text (or on `size`, if set) runs the action and closes the screen. HUD elements are not clickable."
    },
    example: `# Обычная надпись с тенью и цветом
text "&6Добро пожаловать, %player%!" at 0, -60 color #FFD700 shadow

# Кликабельная надпись с тултипом и keep open
text "&a[Нажать для бонуса]" at 0, -35 run GiveBonus(player) keep open tooltip "&7Выдаст 10 монет"

# Текст с id для обновления через set text of screen
text "&fСчёт: 0" id "score" at 0, -10 anchor center`,
    since: "0.1.0", related: ["eff-open-screen","screen-layout","struct-function"]
  },
  {
    id: "screen-button", category: "screen",
    name: { ru: "Кнопка", en: "Button" },
    syntax: [
      "button \"<label>\" [at <X> <Y>] [size <W>x<H>] [anchor <point>] [button_style default|outline|ghost|neon|pill] [key <key>] run \"/<command>\" [keep open]",
      "button \"<label>\" [at <X> <Y>] [size <W>x<H>] [anchor <point>] [key <key>] run <Function>(<args>) [keep open]",
      "button \"<label>\" [at <X> <Y>] [size <W>x<H>] [anchor <point>] [id <name>] [hidden] close"
    ],
    desc: {
      ru: "Кнопка (по умолчанию 100x20). `run \"/cmd\"` выполняет команду от игрока, `run MyFunc(player, 10)` (или `function MyFunc(...)`) вызывает функцию скрипта на сервере. По умолчанию клик закрывает экран (сохранено поведение для старых скриптов); если дописать **`keep open`**, команда или функция выполнится **без закрытия экрана**. Параметр **`key <клавиша>`** (или `hotkey <клавиша>`, например `key w`, `key up`, `key space`) назначает кнопке горячую клавишу в открытом окне (независимо от раскладки клавиатуры). `id <имя>` позволяет обновлять кнопку на лету, `hidden` — создать скрытой.\n• **Стили кнопки (v1.4.9, Vanilla и NanoVG):** `button_style` (`style` / `shape`): `default` (классическая заливка), `outline` (контурная), `ghost` (прозрачная с подсветкой при наведении), `neon` (неоновая рамка со свечением), `pill` (капсула). Дополнительно поддерживаются `bg`, `gradient`, `border`, `border_width`, `radius`, `shadow`, `blur`.",
      en: "A button (100x20 by default). `run \"/cmd\"` runs a command as the player, `run MyFunc(player, 10)` (or `function MyFunc(...)`) calls a script function on the server. By default clicking closes the screen (preserving backward compatibility); adding **`keep open`** runs the command or function **without closing the screen**. **`key <key>`** (or `hotkey <key>`, e.g. `key w`, `key up`, `key space`) binds a layout-independent physical hotkey to the button while the screen is open. `id <name>` allows live updates, `hidden` starts it hidden.\n• **Button styles (v1.4.9, Vanilla & NanoVG):** `button_style` (`style` / `shape`): `default`, `outline`, `ghost`, `neon`, and `pill`. Also supports `bg`, `gradient`, `border`, `border_width`, `radius`, `shadow`, and `blur`."
    },
    example: `# Кнопка с горячей клавишей, стилем neon и без закрытия окна
button "Вверх (W)" at 0, -30 size 100x20 button_style neon color #38BDF8 design nanovg key w run Move(player, "up") keep open tooltip "&7Или нажмите W"

# Контурная и капсульная кнопки
button "&aКупить меч" at 0, 0 size 120x20 button_style pill color #22C55E run BuyItem(player, "diamond_sword", 50) keep open
button "&cЗакрыть" at 0, 30 size 120x20 button_style outline color #EF4444 close`,
    since: "0.1.0", related: ["eff-open-screen","screen-layout","struct-function","event-key"]
  },
  {
    id: "screen-slot", category: "screen",
    name: { ru: "Слот с предметом", en: "Item slot" },
    syntax: [
      "slot <item> [<amount>] [at <X> <Y>] [anchor <point>] [bg #color] [gradient #color] [border #color] [radius <N>]",
      "slot <item> ... run <Function>(<args>)",
      "slot hotbar <1-9>",
      "slot image \"<image>\"",
      "slot text \"<text>\""
    ],
    desc: {
      ru: "Показывает предмет с подсказкой при наведении. Сам по себе слот ничего не берёт. В id можно дописать nbt, как в `give`. `run \"/команда\"`, `run MyFunc(player)` или `close` — хитбокс ЛКМ по прямоугольнику слота на `open screen` (на HUD клика нет). С 0.1.33 слот может показывать предмет из хотбара игрока, картинку или текст (см. «Слоты HUD»). С **v1.4.9** слот также поддерживает полную стилизацию рамки (`bg`, `gradient`, `border`, `border_width`, `radius`, `shadow`, `blur`) в режимах Vanilla и NanoVG.",
      en: "Shows an item with a tooltip on hover. By itself the slot takes nothing. The id may include nbt, as in `give`. `run \"/command\"`, `run MyFunc(player)` or `close` is a left-click hitbox on the slot rectangle in `open screen` (HUD elements are not clickable). Since 0.1.33 a slot can also show an item from the player's hotbar, an image or a text (see “HUD slots”). Since **v1.4.9**, slots also support full frame styling (`bg`, `gradient`, `border`, `border_width`, `radius`, `shadow`, `blur`) in both Vanilla and NanoVG modes."
    },
    example: `# Кликабельный слот товара в магазине
slot diamond 5 at -40, -15 run BuyItem(player, "diamond", 5) keep open tooltip "&bАлмазы x5\\n&eЦена: 250 монет"

# Слот с предметом из 1-го слота хотбара игрока
slot hotbar 1 at 0, -15

# Слот с картинкой и слот с текстом
slot image "example:textures/gui/coin.png" at 40, -15
slot text "Q" at 70, -15`,
    since: "0.1.0", related: ["eff-open-screen","hud-slot","struct-function"]
  },
  {
    id: "screen-image", category: "screen",
    name: { ru: "Картинка", en: "Image" },
    syntax: ["image \"<ns>:<path>.png\" [at <X> <Y>] [size <W>x<H>] [texture <W>x<H>] [anchor <point>] [color #AARRGGBB] [run \"/<command>\" | run <Function>(<args>) | close]"],
    desc: {
      ru: "Рисует текстуру. `texture` — реальный размер файла, `color` — оттенок. `run` (команда или функция) или `close` — хитбокс ЛКМ по `size` (без размера это 16x16) на `open screen`. Картинки из `scriptcraft/resources/assets/<ns>/textures/gui/` сервер отправляет игрокам сам, они показываются сразу.",
      en: "Draws a texture. `texture` is the real file size, `color` tints it. `run` (command or function) or `close` is a left-click hitbox on `size` (16x16 when size is omitted) in `open screen`. Images from `scriptcraft/resources/assets/<ns>/textures/gui/` are sent to players by the server and show up immediately."
    },
    example: `# Баннер с указанием размера файла (texture) и размера на экране (size)
image "example:textures/gui/menu_banner.png" at 0, -85 size 128x32 texture 128x32

# Кликабельная иконка с оттенком (color #AARRGGBB) и тултипом
image "minecraft:textures/item/diamond.png" at -40, 0 size 24x24 texture 16x16 color #FF88FFFF run GiveReward(player) keep open tooltip "&bНажми!"`,
    since: "0.1.0", related: ["eff-open-screen","cmd-reload","struct-function"]
  },
  {
    id: "screen-layout", category: "screen",
    name: { ru: "Позиция и привязка", en: "Position and anchor" },
    syntax: [
      "at <X> <Y>",
      "anchor center",
      "anchor top_left",
      "anchor top",
      "anchor top_right",
      "anchor left",
      "anchor right",
      "anchor bottom_left",
      "anchor bottom",
      "anchor bottom_right"
    ],
    desc: {
      ru: "Элемент выравнивается по точке привязки экрана и сдвигается на `X Y` пикселей (отрицательные — влево и вверх). Все 9 точек привязки и их синонимы:\n• `center` (`middle` — по умолчанию)\n• `top_left`, `top` (`top_center`, `center_top`), `top_right`\n• `left`, `right`\n• `bottom_left`, `bottom` (`bottom_center`, `center_bottom`), `bottom_right`",
      en: "Aligns the element to an anchor point and shifts by `X Y` pixels (negative = left/up). All 9 anchors & aliases:\n• `center` (`middle` — default)\n• `top_left`, `top` (`top_center`, `center_top`), `top_right`\n• `left`, `right`\n• `bottom_left`, `bottom` (`bottom_center`, `center_bottom`), `bottom_right`"
    },
    example: `# Привязка к разным углам и краям экрана
text "&6ScriptCraft" at 6, 6 anchor top_left shadow
text "&eЦентр" at 0, -40 anchor center
text "&7v0.7.6" at -6, -6 anchor bottom_right color #808080`,
    since: "0.1.0", related: ["screen-text","screen-button","hud-layer"]
  },
  {
    id: "screen-click", category: "screen",
    name: { ru: "Хитбокс клика", en: "Click hitbox" },
    syntax: [
      "text \"<text>\" run \"/<command>\"",
      "text \"<text>\" run <Function>(<args>)",
      "image \"<path>\" size <W>x<H> run <Function>(<args>)",
      "text \"<text>\" close",
      "<element> ... hover_sound <sound> [volume <V>] [pitch <P>] [on_hover <Function>(...) | \"/<command>\"]"
    ],
    desc: {
      ru: "ЛКМ и наведение курсора на элементы в `open screen`:\n• **Клик (`run` / `close`)**: работает у `button`, `text`, `image`, `box`, `slot`, `entity`/`player` и строк `row` в `list`. `run \"/команда\"` выполняет команду от игрока, `run MyFunc(player)` вызывает функцию на сервере, `close` закрывает экран (или добавьте `keep open`, чтобы не закрывать).\n• **Звук при наведении (`hover_sound`)**: мгновенно проигрывает клиентский UI-звук (0 мс задержки) в момент входа курсора на элемент или на конкретную строку `row` в `list` (например: `hover_sound block.note_block.hat volume 0.4 pitch 1.35`).\n• **Действие при наведении (`on_hover` / `hover_run`)**: вызывает функцию скрипта или команду один раз при наведении мыши на элемент или строку `row` (например, для живого переключения 3D-превью роли без клика).",
      en: "Left-click and mouse-hover actions in `open screen`:\n• **Click (`run` / `close`)**: supported on `button`, `text`, `image`, `box`, `slot`, `entity`/`player`, and `list` rows (`keep open` prevents closing).\n• **Hover sound (`hover_sound`)**: plays an instant zero-latency client UI sound when the cursor enters an element or an individual `row` in `list` (`hover_sound block.note_block.hat volume 0.4 pitch 1.35`).\n• **Hover action (`on_hover` / `hover_run`)**: runs a script function or command once on hover entry (ideal for live 3D previews without clicking)."
    },
    example: `# ЛКМ по картинке, тексту и слоту (с keep open или закрытием)
image "minecraft:textures/item/diamond.png" at -40, -10 size 32x32 texture 16x16 run GiveReward(player, "diamond") keep open
text "&aВзять алмаз" at -40, 26 run GiveReward(player, "diamond") keep open
slot emerald 1 at 40, -10 run "/shop"
text "&cВыход" at 0, 60 close`,
    since: "0.3.7", related: ["screen-text","screen-image","screen-slot","screen-list","eff-open-screen","struct-function"]
  },
  {
    id: "screen-list", category: "screen",
    name: { ru: "Продвинутый список (размер, разделители, иконки, тултипы, выравнивание)", en: "Advanced List (sizing, separators, inline elements, tooltips, alignment)" },
    syntax: [
      "list [from {<name>::*}] [vertical|horizontal] [at <X> <Y>] [size <W>x<H>] [row_height <N>] [spacing <N>] [scale <S>] [align left|center|right] [header \"<text>\"] [empty_text \"<text>\"] [columns \"W1,W2,...\"] [select] [disabled|active] [background #hex|none] [border #hex|none] [tooltip \"<text>\"] [no scrollbar|no slider]:",
      "row \"<text>\" [width <W>] [height <H>] [align left|center|right] [active|disabled] [item <id> [<N>] | icon \"<path>\"] [head \"<nick|URL|resource>\"] [badge \"<tag>\" [badge_color #hex]] [right \"<text>\"] [bar <0..100|V/M> [bar_color #hex]] [button \"<text>\" [button_run ...]] [color #hex] [tooltip \"<text>\"] [hover_sound <id> [volume <V>] [pitch <P>]] [on_hover <Function>(...)] [run ... | close] [keep open]",
      "separator [\"<section title>\"] [color #hex] [height <H>] [align left|center|right]",
      "empty [<pitch>] [height <H>] [width <W>]"
    ],
    desc: {
      ru: "Полноценный прокручиваемый список для магазинов, лидербордов, инвентарей, вкладок и журналов квестов:\n• **Размер и масштаб**: `size <W>x<H>` задаёт область списка, `row_height <N>` (по умолчанию `14`) увеличивает высоту строк, `spacing <N>` (`gap`) добавляет отступ между позициями, а `scale <S>` масштабирует текст внутри строк.\n• **Индивидуальная ширина и высота позиций**: у любой строки можно указать `width <W>` (например, разная ширина вкладок в `horizontal`-списке или суженная карточка в `vertical`) и `height <H>`, а также задать табличные колонки `columns \"30, 120, 60\"` с разделением ячеек через `|` или `||`.\n• **Разделители и пустые списки**: строка `separator [\"Раздел\"]` рисует линию-разделитель с подписью, `empty [N]` (`spacer`) — пустой отступ. Сам блок `list:` может быть пустым (без строк), а параметр `empty_text \"&7Список пуст\"` автоматически выводит надпись, когда список или `{переменная::*}` пусты.\n• **Активные и неактивные списки / строки**: флаг `disabled` (`inactive`) на `list` делает весь список неактивным (приглушается, клики блокируются; переключается на лету через `enable screen \"id\"` / `disable screen \"id\"`). На отдельных `row` доступны `active` (`selected` — акцентная подсветка выбранного пункта) и `disabled` (строка недоступна для нажатия).\n• **Тултипы**: `tooltip \"...\"` работает и на всём `list`, и индивидуально на каждой строке `row` (а при наведении на `item` без кастомного тултипа показывается ванильное описание предмета).\n• **Элементы внутри строки**: `item <предмет> [<кол-во>]` или `icon \"ns:textures/...\"`, 2D-голова скина `head \"<ник|URL|ресурс>\"`, цветной тег `badge \"VIP\"`, правая подпись/цена `right \"&e500 ⛁\"`, мини-полоса `bar 7/10` и встроенная кнопка `button \"Купить\"`.\n• **Выравнивание**: `align left | center | right` задаётся как для всего списка (включая `header`), так и отдельно для конкретной `row` или `separator`.",
      en: "Full-featured scrollable list for shops, leaderboards, tabs, quest logs, and menus:\n• **Sizing & Scale**: `size <W>x<H>`, `row_height <N>` (default `14`), `spacing <N>` (`gap`), and `scale <S>`.\n• **Per-item Width & Columns**: set `width <W>` and `height <H>` on any specific `row` (ideal for variable-width `horizontal` tabs or custom vertical cards), or define multi-column widths via `columns \"30, 120, 60\"` using `|` / `||` in row text.\n• **Separators & Empty Lists**: `separator [\"Section\"]` draws a labeled divider; `empty [N]` (`spacer`) adds blank space; empty `list:` blocks are valid and `empty_text \"&7Empty\"` displays centered text when 0 rows exist.\n• **Active / Inactive Lists & Rows**: `disabled` (`inactive`) dims the entire list and blocks clicks (toggle live via `enable/disable screen \"id\"`); per-row `active` (`selected`) highlights the active entry and `disabled` locks an individual row.\n• **Tooltips**: `tooltip \"...\"` is supported both on the `list` and on each individual `row` (plus vanilla item tooltips on inline `item` icons).\n• **Inline Row Elements**: `item <id> [<count>]` / `icon \"...\"`, 2D player face `head \"<nick|URL|resource>\"`, `badge \"VIP\"`, right-aligned `right \"&e500\"`, inline `bar 7/10`, and mini action `button \"Buy\"`.\n• **Alignment**: `align left | center | right` on the `list` and per `row` / `separator`."
    },
    example: `# Продвинутый магазин с иконками, разделителями, бейджами, ценами и тултипами:
list vertical at -75 0 size 195x155 row_height 20 spacing 2 header "&6&lЛавка снаряжения" align left empty_text "&7Товаров пока нет" select id shop_list:
	row "&fАлмазный меч" item diamond_sword badge "ХИТ" right "&e500 ⛁" tooltip "&bУрон +7%nl%&aНажмите для покупки" run Buy(player, "diamond_sword") keep open
	separator "&7Зелья и еда" align center
	row "&fЗолотое яблоко" item golden_apple 4 right "&e120 ⛁" active run Buy(player, "golden_apple") keep open
	empty 6
	row "&7Элитры" item elytra right "&c2500 ⛁" disabled tooltip "&cТребуется 25 уровень!"

# Горизонтальные вкладки с разной шириной конкретных позиций:
list horizontal at 0 -90 size 240x22 row_height 18 spacing 4 align center no scrollbar:
	row "&eПрофиль" width 68 active keep open
	row "&fДостижения и квесты" width 118 run OpenQuests(player) keep open
	row "&7⚙" width 28 tooltip "&7Настройки" run OpenSettings(player) keep open`,
    since: "0.3.7", related: ["screen-list-row-boxes","screen-text-animations","screen-entity-player","screen-click","eff-open-screen","screen-dynamic","expr-variable","ph-loop-index","struct-function"]
  },
  {
    id: "screen-dynamic", category: "screen",
    name: { ru: "Динамическое обновление экрана", en: "Dynamic screen updates" },
    syntax: [
      "update screen [\"<title>\"] [for <target>]:",
      "set text of screen \"<id>\" [for <target>] to \"<text>\"",
      "set image of screen \"<id>\" [for <target>] to \"<texture>\"",
      "set skin of screen|hud [element] \"<id>\" [for <target>] to \"<nick|URL|resource>\"",
      "set entity of screen|hud [element] \"<id>\" [for <target>] to \"<entity_id>\"",
      "set weapon|offhand|helmet|chestplate|leggings|boots of screen|hud [element] \"<id>\" [for <target>] to <item{nbt} | none>",
      "equip screen|hud [element] \"<id>\" [for <target>] with [weapon|offhand|helmet|chestplate|leggings|boots] <item{nbt}>",
      "clear equipment of screen|hud [element] \"<id>\" [for <target>]",
      "set anim of screen|hud [element] \"<id>\" [for <target>] to \"<ns:anim | none>\"",
      "play anim \"<ns:anim>\" on screen|hud [element] \"<id>\" [for <target>]",
      "stop anim on screen|hud [element] \"<id>\" [for <target>]",
      "set walk|sneaking of screen|hud [element] \"<id>\" [for <target>] to true|false",
      "set color|border of screen|hud [element] \"<id>\" [for <target>] to #AARRGGBB",
      "set dim of screen [for <target>] to true|false",
      "set spin of screen|hud [element] \"<id>\" [for <target>] to [left|right] <speed>",
      "set look of screen|hud [element] \"<id>\" [for <target>] to cursor | none | <X> <Y>",
      "set position of screen \"<id>\" [for <target>] to <X> <Y>",
      "set size of screen \"<id>\" [for <target>] to <W> <H>",
      "move screen \"<id>\" [for <target>] to <X> <Y>",
      "set item of screen \"<id>\" [for <target>] to <item> [<amount>]",
      "set value of screen bar \"<id>\" [for <target>] to <value>",
      "enable screen \"<id>\" [for <target>]",
      "disable screen \"<id>\" [for <target>]",
      "show screen \"<id>\" [for <target>]",
      "hide screen \"<id>\" [for <target>]",
      "remove screen \"<id>\" [from <target>]",
      "clear screen [of <target>]",
      "close screen [of <target>]"
    ],
    desc: {
      ru: "Обновляет уже открытый кастомный экран (`screen`) или активный `hud` игрока на лету **без повторного `open screen` и без пересоздания окна** (фокус, прокрутка и зажатые клавиши сохраняются). **Живое автообновление GUI (v1.5.1):** все глобальные `{переменные}` (включая списки `list from {x::*}`), кастомные `attribute` и серверные выражения (`%formatted time%`, `%online%`, `%tps%`, `%prefix%` и др.) на открытом экране обновляются автоматически без ручных циклов, а клиентские плейсхолдеры (`%client_time%`, `%client_time_sec%`, `%client_date%`, `%client_datetime%`, `%fps%`, `%ping%`) обновляются каждый кадр во всех элементах (включая кнопки, списки, ползунки, переключатели и подсказки полей ввода). ID элементов и групп поддерживают динамические плейсхолдеры вроде `id \"panel_%player%\"` с регистронезависимым поиском. Поддерживается динамическая выдача оружия и брони, смена и остановка 3D-анимаций, поз, цветов и рамок, затемнения фона, скина, моба, вращения, взгляда, координат и размеров.",
      en: "Updates a player's currently open custom `screen` or active `hud` on the fly **without re-running `open screen` and without recreating the GUI** (focus, scroll and held keys are preserved). **Live GUI auto-refresh (v1.5.1):** global `{variables}` (including `list from {x::*}`), custom `attribute`s, and server expressions (`%formatted time%`, `%online%`, `%tps%`, `%prefix%`, etc.) inside an open screen update automatically in real time, while client-side placeholders (`%client_time%`, `%client_time_sec%`, `%client_date%`, `%client_datetime%`, `%fps%`, `%ping%`) refresh every frame across all elements (including buttons, lists, sliders, toggles, and input hints). Element and group IDs support dynamic placeholders such as `id \"panel_%player%\"` with case-insensitive lookup. Supports dynamic weapon & armor equipping, live 3D animation switching, poses, fill & border colors, screen background darkening, 3D skin/entity/spin/look, coordinates, and size."
    },
    example: `# Точечное обновление текста, скин-модели, активности списка и видимости
set text of screen "score" for player to "&eОчки: &f%{score::%player%}%"
set skin of screen "hero_preview" for player to "ElgerElg"
set spin of screen "hero_preview" for player to right 45
disable screen "shop_list" for player
enable screen "shop_list" for player

# Пакетное обновление или добавление элементов без переоткрытия экрана
update screen for player:
	image "example:textures/gui/coin.png" id "apple" at {-ax} {-ay} size 12x12`,
    since: "0.6.2", related: ["eff-open-screen","screen-entity-player","screen-list","screen-button","event-screen-open","event-key","hud-dynamic"]
  },
  {
    id: "hud-look-inspect", category: "hud",
    name: {
      ru: "Look-HUD при наведении прицела (инфокарточки без лагов)",
      en: "Look-Triggered HUD Cards (Zero-Lag Aim Inspect)"
    },
    syntax: [
      "create hud \"<group>\" [for <target>] on_look <block|player|entity|npc|location|any> [\"<filter>\"] [range <R>] [above_target [offset <Y>]]:",
      "create hud \"<group>\" [for <target>] on_look location <X> <Y> <Z> [radius <r>] [range <R>] [above_target [offset <Y>]]:"
    ],
    desc: {
      ru: "Клиентский реактивный HUD, который **сам появляется при наведении прицела** на блок, игрока, сущность/моба, NPC или конкретную точку мира (`location X Y Z radius r`) и плавно исчезает (`exit_anim`), когда игрок отводит взгляд — **без `on move`, без серверного цикла и без лагов**!\n• **Как работает гибрид клиент + сервер:** клиент выполняет лёгкий raycast (~10 Гц) и мгновенно (0 мс) показывает карточку с клиентскими плейсхолдерами (`%target%`, `%target_name%`, `%target_id%`, `%target_kind%`, `%target_type%`, `%target_hp%`, `%target_max_hp%`, `%target_distance%`, `%target_x%`, `%target_y%`, `%target_z%`, `%target_block%`, `%parent_block%`, `%target_facing%`, `%target_npc%`). Если в элементах HUD использованы серверные `{переменные}`, кастомные атрибуты или выражения цели (**улучшено в v1.5.5** — работают `prefix of target`, `suffix of target`, `group of target`, `meta \"key\" of target`, `health of target`, `target's ...`, `attribute \"...\" of target`, а также готовые `%target_prefix%`, `%target_suffix%`, `%target_group%`, `%target_display_name%`, `%target_gamemode%`, `%target_ping%`, `%target_level%`, `%target_tool%`, `%target_armor%`, `%target_food%` и др.), сервер автоматически вычисляет их в контексте цели при наведении и обновляет раз в 5 тиков только пока игрок смотрит (без мелькания сырых `%...%` до первого ответа сервера!).\n• **Режим `above_target [offset <Y>]`:** проецирует HUD в 3D прямо над целью (игроком, мобом, NPC, блоком или точкой). Без `above_target` карточка рисуется по обычному `anchor` на экране (например `top` или `center`).\n• **Фильтры и `geo_collider`:** фильтр поддерживает маски (`\"unionmc_scprp:*door*\"`, `\"*button*\"`, имя игрока/NPC, тип моба); при наведении на невидимую ячейку автохитбокса `scriptcraft:geo_collider` автоматически определяется исходный блок `ParentBlock` (`%parent_block%`).\n• **Управление и Studio:** удаляется обычным `remove hud \"<group>\"` или `clear hud`; при `/sc reload` и входе игрока автоматически пересинхронизируется. В **Studio HUD Editor** есть блок настройки `Взгл:` и кнопка **`+Карт`** для создания готовой инфокарточки с цепочкой анимаций.",
      en: "A client-driven reactive HUD that **automatically appears when aiming at** a block, player, entity/mob, NPC, or exact world point (`location X Y Z radius r`) and smoothly fades out (`exit_anim`) when looking away — **no `on move`, no server polling loop, and zero lag**.\n• **Hybrid client + server architecture:** the client runs a lightweight ~10 Hz raycast and displays the card in 0ms using instant client placeholders (`%target%`, `%target_name%`, `%target_id%`, `%target_kind%`, `%target_type%`, `%target_hp%`, `%target_max_hp%`, `%target_distance%`, `%target_x%`, `%target_y%`, `%target_z%`, `%target_block%`, `%parent_block%`, `%target_facing%`, `%target_npc%`). Whenever the HUD also uses server `{variables}`, custom attributes, or target expressions (**upgraded in v1.5.5** — supports `prefix of target`, `suffix of target`, `group of target`, `meta \"key\" of target`, `health of target`, `target's ...`, `attribute \"...\" of target`, plus ready placeholders `%target_prefix%`, `%target_suffix%`, `%target_group%`, `%target_display_name%`, `%target_gamemode%`, `%target_ping%`, `%target_level%`, `%target_tool%`, `%target_armor%`, `%target_food%`, etc.), the server evaluates them in target context on aim change and live-refreshes every 5 ticks only while looking (with zero raw `%...%` flash before the first server sync).\n• **`above_target [offset <Y>]` mode:** projects the HUD in 3D right above the targeted block, player, mob, NPC, or hotspot. Omit `above_target` to render at any normal screen `anchor` (`top`, `center`, etc.).\n• **Wildcard filters & `geo_collider`:** filters support wildcards (`\"myrpg:*door*\"`, `\"*button*\"`, player/NPC IDs, entity types); aiming at an auto-hitbox `scriptcraft:geo_collider` cell automatically resolves its source `ParentBlock` (`%parent_block%`).\n• **Lifecycle & Studio:** removed with standard `remove hud \"<group>\"` or `clear hud`; automatically resyncs on join and `/sc reload`. In **Studio HUD Editor**, configure `Look:` directly or click **`+Card`** to insert a ready-made inspect card with chained animations."
    },
    example: {
      ru: `# 1. Плавающая 3D-инфокарточка над любым игроком с префиксом, суффиксом, серверной переменной и цепочкой анимаций (v1.5.5)
on join or load:
	create hud "player_inspect" for player on_look player range 10 above_target offset 0.8 enter_anim slide_fade_up exit_anim fade_out:
		box at 0 0 size 178x48 anchor center color #E60B1120 gradient #E6152238 border #FF38BDF8 radius 6 shadow blur layer 0 id card_bg design nanovg enter_anim elastic_pop
		text "&f%prefix of target%&b&l%target_name%&f%suffix of target%" at 0 -12 anchor center shadow layer 1 id card_title design nanovg text_anim typewriter text_speed 1.6 anim_after "card_bg" anim_delay -90
		text "&7Роль: &e%{role::%target%}%  &8|  &a%target_hp%&7/%target_max_hp% HP  &8|  &7%target_ping%ms" at 0 7 anchor center shadow layer 1 id card_sub design nanovg enter_anim slide_fade_up anim_after "card_title:text" anim_delay -50

# 2. Подсказка на экране при взгляде на кастомные кнопки/двери (учитывает geo_collider ParentBlock!)
on join or load:
	create hud "btn_hint" for player on_look block "*button*" range 4 enter_anim pop exit_anim fade_out:
		box at 0 32 size 140x22 anchor center color #D9111827 border #FFFACC15 radius 5 design nanovg
		text "&e[ПКМ] &fНажать (%target_distance%м)" at 0 32 anchor center shadow layer 1 design nanovg`,
      en: `# 1. Floating 3D inspect card above any player with prefix, suffix, live variable, and chained animations (v1.5.5)
on join or load:
	create hud "player_inspect" for player on_look player range 10 above_target offset 0.8 enter_anim slide_fade_up exit_anim fade_out:
		box at 0 0 size 178x48 anchor center color #E60B1120 gradient #E6152238 border #FF38BDF8 radius 6 shadow blur layer 0 id card_bg design nanovg enter_anim elastic_pop
		text "&f%prefix of target%&b&l%target_name%&f%suffix of target%" at 0 -12 anchor center shadow layer 1 id card_title design nanovg text_anim typewriter text_speed 1.6 anim_after "card_bg" anim_delay -90
		text "&7Role: &e%{role::%target%}%  &8|  &a%target_hp%&7/%target_max_hp% HP  &8|  &7%target_ping%ms" at 0 7 anchor center shadow layer 1 id card_sub design nanovg enter_anim slide_fade_up anim_after "card_title:text" anim_delay -50

# 2. Screen prompt when looking at custom buttons (resolves geo_collider ParentBlock automatically)
on join or load:
	create hud "btn_hint" for player on_look block "*button*" range 4 enter_anim pop exit_anim fade_out:
		box at 0 32 size 140x22 anchor center color #D9111827 border #FFFACC15 radius 5 design nanovg
		text "&e[RMB] &fPress (%target_distance%m)" at 0 32 anchor center shadow layer 1 design nanovg`
    },
    since: "1.5.4", related: ["event-look-at", "hud-create", "screen-anim-chains", "screen-ui-animations", "expr-geo-collider-parent"]
  },
  {
    id: "hud-create", category: "hud",
    name: { ru: "Создать HUD", en: "Create HUD" },
    syntax: [
      "create hud \"<group>\":",
      "create hud \"<group>\" for <target>:"
    ],
    desc: {
      ru: "Рисует поверх экрана игры группу элементов, перечисленных с отступом ниже: `text`, `image`, `slot`, `bar`, `hotbar`, `list`, `entity`/`player` (кнопок нет — HUD не принимает клики). Имя группы и `id` элементов поддерживают латиницу, цифры, `_ . -` и динамические плейсхолдеры вроде `\"hud_%player%\"` или `id \"bar_%player%\"` (v1.5.1 — раскрываются при создании, скрытии, удалении и обновлении, с регистронезависимым поиском). Повторный `create hud` с тем же именем заменяет группу целиком (если ничего не изменилось — пакет не отправляется). **Живое автообновление в реальном времени (v1.4.9):** все глобальные `{переменные}` (включая списки `{list::*}` и вычисления вроде `%round({coins::%player%})%`), кастомные `attribute`, а также любые живые серверные выражения (`%prefix%`, `%suffix%`, `%group%`, `%prefix of player%`, `%online%`, `%tps%`, `%world%`, `%gamemode%`, `%region at player%`, `%amount of ...%`, `bar value <выражение>`, `list from {x::*}`) обновляются автоматически — пакет уходит только этому игроку и только если итоговый текст/значение реально изменились. Одноразовые значения события (`%arg-1%`, `%message%`, `%{_local}%`) фиксируются в момент создания HUD. HUD хранится на сервере: после перезахода игрок получает его снова, при остановке сервера он очищается. `/sc reload` и `/sc reload <скрипт>` заново применяют HUD из `on load` и `on join` этого скрипта игрокам, которые уже онлайн: `create hud for player` без игрока в контексте идёт всем онлайн. Группа запоминает создавший её скрипт: `/sc disable` этого скрипта убирает её у всех. До 128 элементов на игрока.",
      en: "Draws a group of elements over the game screen, listed indented below: `text`, `image`, `slot`, `bar`, `hotbar`, `list`, `entity`/`player` (no buttons — the HUD takes no clicks). Group names and element `id`s allow Latin letters, digits, `_ . -`, and dynamic placeholders such as `\"hud_%player%\"` or `id \"bar_%player%\"` (v1.5.1 — resolved on create, show/hide, remove, and update with case-insensitive matching). Running `create hud` again with the same name replaces the whole group (nothing is sent if nothing changed). **Real-time live auto-refresh (v1.4.9):** all global `{variables}` (including `{list::*}` wildcards and math such as `%round({coins::%player%})%`), custom `attribute`s, and any live server expressions (`%prefix%`, `%suffix%`, `%group%`, `%prefix of player%`, `%online%`, `%tps%`, `%world%`, `%gamemode%`, `%region at player%`, `%amount of ...%`, `bar value <expr>`, `list from {x::*}`) refresh automatically — packets go only to that player and only when the rendered value actually changes. One-shot event values (`%arg-1%`, `%message%`, `%{_local}%`) are baked at HUD creation time. The HUD is kept on the server: players get it back after re-joining, and it is cleared when the server stops. `/sc reload` and `/sc reload <script>` reapply that script's HUD from `on load` and `on join` for players already online: `create hud for player` with no player in context goes to everyone online. A group remembers the script that created it: `/sc disable` of that script removes it for everyone. Up to 128 elements per player."
    },
    example: `# HUD, автоматически обновляемый при изменении переменной
on join or load:
	create hud "stats" for player:
		hotbar color #FFD700
		bar "hp" value health at -51, -28 size 80x8 anchor bottom color #E53935
		text "&c%health%/%max_health%" at -51, -38 anchor bottom shadow layer 3
		text "&eМонеты: %{coins::%player%}%" at 6, 6 anchor top_left shadow`,
    since: "0.1.33", related: ["hud-dynamic","hud-bar","hud-hotbar","hud-slot","hud-layer","hud-show-hide","eff-open-screen"]
  },
  {
    id: "hud-dynamic", category: "hud",
    name: { ru: "Динамическое обновление HUD", en: "Dynamic HUD updates" },
    syntax: [
      "show hud element \"<id>\" [for|to <target>]",
      "hide hud element \"<id>\" [for|from|to <target>]",
      "update hud [\"<group>\"] [for <target>]:",
      "set text of hud \"<id>\" [for <target>] to \"<text>\"",
      "set image of hud \"<id>\" [for <target>] to \"<texture>\"",
      "set position of hud \"<id>\" [for <target>] to <x> <y>",
      "move hud \"<id>\" [for <target>] to <x> <y>",
      "set size of hud \"<id>\" [for <target>] to <width> <height>",
      "set scale of hud \"<id>\" [for <target>] to <scale>",
      "set rotation of hud \"<id>\" [for <target>] to <degrees>",
      "set item of hud \"<id>\" [for <target>] to <item> [<amount>]",
      "set value|max of hud bar \"<id>\" [for <target>] to <value>"
    ],
    desc: {
      ru: "В блоке `update hud` укажите полное описание каждого изменяемого элемента с явным уникальным `id`. Остальные элементы, их порядок и видимость сохраняются. С именем существующей группы можно также добавить новые элементы. Чужие ID и отсутствующие группы пропускаются. Без имени группы обновляются только существующие ID во всех группах игрока. Команды `hide hud element` и `show hud element` пишутся отдельно от блока. Они действуют только на указанный ID, даже если так же называется группа. Чтобы изменить одно свойство, используйте `set` или `move`. Команды для цвета, моделей, экипировки и анимаций перечислены в разделе об обновлении экрана.",
      en: "In an `update hud` block, supply the full definition of each changed element with an explicit unique `id`. Other elements, draw order and visibility are preserved. Name an existing group to also add new elements. Missing groups and IDs owned by other groups are skipped. Without a group, only existing IDs across the player's HUD are updated. Write `hide hud element` and `show hud element` outside the block to target one ID even if a group has the same name. Use `set` or `move` for a single property. See dynamic screen updates for colors, models, equipment and animations."
    },
    example: `on join:
    create hud "stats" for player:
        text "Coins" id "coins" at 8 8
        bar "hp" value health at 8 24 size 80x8
    update hud "stats" for player:
        text "Coins: 10" id "coins" at 8 8
        text "Level 1" id "level" at 8 38
    move hud "level" for player to 12 40
    hide hud element "coins" for player
    wait 2 seconds
    show hud element "coins" for player`,
    since: "1.4.7", related: ["hud-create","hud-bar","hud-show-hide","screen-dynamic"]
  },
  {
    id: "hud-bar", category: "hud",
    name: { ru: "Полоса прогресса", en: "Progress bar" },
    syntax: [
      "bar [\"<name>\"] [value <expression|source>] [max <expression|source>] [bar_style rect|pill|segmented|chevron|ring|radial|arc|framed]",
      "bar \"armor\" value attribute \"armor\" of player max attribute_max \"armor\" of player bar_style pill color #2DD4BF color2 #0EA5E9 smooth shimmer",
      "    [direction left_to_right|right_to_left|bottom_to_top|top_to_bottom|ring|radial] [segments <2..32>] [thickness <px>]",
      "    [size <W>x<H>] [color #fill] [color2 #grad] [background #color|\"image\"|none] [border #color] [border_width <N>] [radius <N>]",
      "    [fill \"image\"] [texture <W>x<H>] [text \"<label>\"] [shadow] [smooth] [trail] [trail_color #color] [shimmer] [stripes] [pulse_low] [glow]"
    ],
    desc: {
      ru: "Прямая, сегментированная, дуговая или круговая полоса прогресса (по умолчанию `80x8`, `left_to_right`). Работает в **Vanilla** и **NanoVG** режимах, в HUD и в `open screen`.\n• **Выражения и кастомные атрибуты в `value` / `max` (v1.4.9):** помимо чисел, `{переменных}` и живых клиентских источников (`health`, `max_health`, `absorption`, `food`, `saturation`, `armor`, `air`, `max_air`, `xp`, `level`), теперь можно писать **любые выражения ScriptCraft** прямо в `value` и `max` — например `attribute \"armor\" of player`, `attribute_max \"armor\" of player`, `max attribute \"armor\" of player`, `{mana::%player%} + 10`, `({max_mana::%player%} * 2)`. Если в `value` указан `attribute \"<id>\" of ...` без `max`, максимум автоматически подставляется как `attribute_max \"<id>\" of ...`. В HUD полосы с атрибутами и переменными автоматически обновляются при записи и регенерации!\n• **8 форм (`bar_style` / `shape` / `style`, v1.4.9):** `rect` (классический прямоугольник), `pill` (капсула), `segmented` (RPG-деления, число задаётся `segments <2..32>`), `chevron` (скошенные sci-fi секции), `ring` (кольцо, толщина `thickness <px>`), `radial` (круговой сектор), `arc` (дуга-спидометр 240°), `framed` (многослойная скошенная рамка).\n• **Цвета, рамка и эффекты (v1.4.9):** `color #fill`, второй цвет градиента `color2` (`gradient`), `background` (`bg`), `border` + `border_width`, скругление `radius`, цвет шлейфа `trail_color`, `smooth`, `trail`, а также живые анимации `shimmer` (бегущий блик), `stripes` (диагональные полосы), `pulse_low` (тревожная пульсация при <25%) и `glow` (внешнее свечение) — или через `bar_anim shimmer|stripes|pulse_low|glow`.",
      en: "Linear, segmented, arc, or circular progress bar (default `80x8`, `left_to_right`). Renders in both **Vanilla** and **NanoVG** modes across HUDs and `open screen`.\n• **Full expressions & custom attributes in `value` / `max` (v1.4.9):** in addition to numbers, `{variables}`, and live client sources (`health`, `max_health`, `absorption`, `food`, `saturation`, `armor`, `air`, `max_air`, `xp`, `level`), you can now write **any ScriptCraft expression** directly in `value` and `max` — such as `attribute \"armor\" of player`, `attribute_max \"armor\" of player`, `max attribute \"armor\" of player`, `{mana::%player%} + 10`, or `({max_mana::%player%} * 2)`. When `value` uses `attribute \"<id>\" of ...` and `max` is omitted, `max` automatically defaults to `attribute_max \"<id>\" of ...`. Attribute- and variable-bound HUD bars auto-refresh on writes and regeneration.\n• **8 bar shapes (`bar_style` / `shape` / `style`, v1.4.9):** `rect`, `pill`, `segmented` (with `segments <2..32>`), `chevron` (slanted sci-fi cells), `ring` (custom `thickness <px>`), `radial` (pie sector), `arc` (240-degree gauge), and `framed` (beveled RPG frame).\n• **Colors, border & live effects (v1.4.9):** `color`, gradient `color2` (`gradient`), `background` (`bg`), `border` + `border_width`, `radius`, `trail_color`, `smooth`, `trail`, plus `shimmer`, `stripes`, `pulse_low` (warning pulse below 25%), and `glow` (or `bar_anim shimmer|stripes|pulse_low|glow`)."
    },
    example: `# Полоса кастомного атрибута с выражением max, градиентом и бликом (v1.4.9)
bar "armor" value attribute "armor" of player max attribute_max "armor" of player bar_style pill at 8 -44 size 124x11 anchor bottom_left color #2DD4BF color2 #0284C7 background #CC0F172A border #6638BDF8 text "&f%value%/%max%" shadow smooth trail shimmer design nanovg

# Кольцо здоровья с настраиваемой толщиной и пульсацией при <25% HP
bar "hp_ring" value health of player max max health of player bar_style ring thickness 6 at 8 -68 size 44x44 anchor bottom_left color #22C55E color2 #10B981 background #AA1E1B2E text "%health%" shadow smooth trail pulse_low glow design nanovg

# Сегментированная полоса стамины и дуга-спидометр (arc)
bar "stamina" value {stamina::%player%} max ({max_stamina::%player%} + 20) bar_style segmented segments 10 at 8 -26 size 124x10 anchor bottom_left color #F59E0B background #AA1C1917 stripes
bar "speed" value {speed::%player%} max 100 bar_style arc thickness 5 at -16 -16 size 52x52 anchor bottom_right color #38BDF8 color2 #A855F7 text "%value%" shadow design nanovg`,
    since: "0.1.33", related: ["hud-bar-sources","hud-set-bar","hud-layer","hud-create"]
  },
  {
    id: "hud-bar-sources", category: "hud",
    name: { ru: "Источники полос и плейсхолдеры HUD", en: "Bar sources and HUD placeholders" },
    syntax: [
      "health | max_health | absorption | food | saturation | armor | air | max_air | xp | level",
      "%health% %food% ... | %value% %max% %percent%"
    ],
    desc: {
      ru: "Если `value`/`max` полосы — имя клиентского источника, клиент сам берёт значение у игрока каждый кадр: полоса HP всегда актуальна без пакетов и без событий (`xp` — прогресс уровня от 0 до 1). Те же имена работают как плейсхолдеры `%health%` в любом тексте HUD и экранов, а внутри `text` полосы есть `%value%`, `%max%`, `%percent%`.\n• **Все серверные выражения и переменные в реальном времени (v1.4.9):** в HUD автоматически обновляются не только клиентские источники и простые `{переменные}`, но и **все** живые серверные выражения — списки `{list::*}`, формулы вроде `%round({coins::%player%} / 10)%`, LuckPerms (`%prefix%`, `%suffix%`, `%group%`, `%groups%`, `%prefix of player%`), `%online%`, `%tps%`, `%world%`, `%world_name%`, `%gamemode%`, `%x%`/`%y%`/`%z%`, `%region at player%`, `%targeted player%`, `%amount of ...%`, кастомные `attribute`, выражения в `bar value`/`max`, а также `list` и `list from {x::*}`. Пакет уходит игроку только при фактическом изменении значения. Открытый `open screen` по-прежнему не обновляется автоматически — это снимок на момент открытия.",
      en: "If a bar's `value`/`max` is a client source name, the client reads it from the player every frame with zero packets (`xp` is level progress from 0 to 1). The same names work as `%health%`-style placeholders in any HUD or screen text, and inside a bar's `text` you also have `%value%`, `%max%`, `%percent%`.\n• **All server expressions & variables in real time (v1.4.9):** HUDs automatically refresh not only client sources and plain `{variables}`, but **all** live server expressions — `{list::*}` wildcards, math such as `%round({coins::%player%} / 10)%`, LuckPerms (`%prefix%`, `%suffix%`, `%group%`, `%groups%`, `%prefix of player%`), `%online%`, `%tps%`, `%world%`, `%world_name%`, `%gamemode%`, `%x%`/`%y%`/`%z%`, `%region at player%`, `%targeted player%`, `%amount of ...%`, custom `attribute`s, `bar value`/`max` expressions, as well as `list` and `list from {x::*}`. Packets are sent only when the output actually changes. An open `open screen` remains a snapshot from when it opened."
    },
    example: {
      ru: `# Клиентские источники (60 FPS без пакетов) + живые серверные выражения в реальном времени (v1.4.9)
on join or load:
	create hud "live_stats" for player:
		text "%prefix% &f%player% &7| &aОнлайн: %online% &7| &bTPS: %tps%" at 8 8 anchor top_left shadow
		text "&eМонеты: &f%round({coins::%player%})% &7| &dМир: %world_name% &7| &7Роли: %{roles::%player%::*}%" at 8 22 anchor top_left shadow
		bar "diamonds" value amount of diamond in player's inventory max 64 at 8 36 size 110x8 anchor top_left color #38BDF8 text "%value%/%max%" shadow
		bar "food" value food direction right_to_left size 80x8 anchor bottom at 51, -28 color #F59E0B text "%percent%%"`,
      en: `# Client sources (60 FPS, zero packets) + live server expressions in real time (v1.4.9)
on join or load:
	create hud "live_stats" for player:
		text "%prefix% &f%player% &7| &aOnline: %online% &7| &bTPS: %tps%" at 8 8 anchor top_left shadow
		text "&eCoins: &f%round({coins::%player%})% &7| &dWorld: %world_name% &7| &7Roles: %{roles::%player%::*}%" at 8 22 anchor top_left shadow
		bar "diamonds" value amount of diamond in player's inventory max 64 at 8 36 size 110x8 anchor top_left color #38BDF8 text "%value%/%max%" shadow
		bar "food" value food direction right_to_left size 80x8 anchor bottom at 51, -28 color #F59E0B text "%percent%%"`
    },
    since: "0.1.33", related: ["hud-bar","hud-set-text"]
  },
  {
    id: "hud-hotbar", category: "hud",
    name: { ru: "Свой хотбар", en: "Custom hotbar" },
    syntax: ["hotbar [at <X> <Y>] [anchor <point>] [size <W>x<H>] [spacing <N>] [color #highlight] [no frame] [id <name>] [layer <N>]"],
    desc: {
      ru: "Ряд из 9 слотов с настоящими предметами хотбара игрока; выбранный слот обводится цветом `color`. По умолчанию — внизу по центру, как ванильный. `spacing` — шаг между слотами (по умолчанию размер слота + 2), `size` — размер слота (по умолчанию 18). С `id hb` слоты получают имена `hb1`…`hb9`. Ванильный хотбар прячется отдельно: `hide vanilla hotbar`.",
      en: "A row of 9 slots showing the player's real hotbar items; the selected slot is outlined in `color`. By default it sits at the bottom centre like the vanilla one. `spacing` is the step between slots (slot size + 2 by default), `size` is the slot size (18 by default). With `id hb` the slots are named `hb1`…`hb9`. Hide the vanilla hotbar separately: `hide vanilla hotbar`."
    },
    example: `# Заменить ванильный хотбар вертикальным/сдвинутым кастомным
on join or load:
	hide vanilla hotbar for player
	create hud "custom_hb" for player:
		hotbar anchor bottom at 0, -4 spacing 22 size 20x20 color #55FF55 id hb`,
    since: "0.1.33", related: ["hud-slot","hud-vanilla","hud-create"]
  },
  {
    id: "hud-slot", category: "hud",
    name: { ru: "Слоты HUD: предмет, хотбар, картинка, текст", en: "HUD slots: item, hotbar, image, text" },
    syntax: [
      "slot <item> [<amount>]",
      "slot hotbar <1-9>",
      "slot image \"<ns>:<path>.png\"",
      "slot text \"<text>\"",
      "... [at <X> <Y>] [anchor <point>] [size <W>x<H>] [color #highlight] [no frame] [id <name>] [layer <N>]"
    ],
    desc: {
      ru: "Слот (18x18 с рамкой) может содержать предмет, предмет из слота хотбара игрока, картинку или короткий текст. `no frame` — без рамки, `size` масштабирует содержимое. Работает и в HUD, и в `open screen`.",
      en: "A slot (18x18 with a frame) can hold an item, the item from one of the player's hotbar slots, an image or a short text. `no frame` removes the frame, `size` scales the content. Works both in the HUD and in `open screen`."
    },
    example: `# Все 4 режима слота: предмет, хотбар, картинка, текст
slot diamond 5 at 6, 6 anchor top_left
slot hotbar 1 at 28, 6 anchor top_left size 22x22
slot image "example:textures/gui/coin.png" at 54, 6 anchor top_left no frame
slot text "Q" at 76, 6 anchor top_left color #FFD700`,
    since: "0.1.33", related: ["hud-hotbar","screen-slot","hud-create"]
  },
  {
    id: "hud-layer", category: "hud",
    name: { ru: "Слои (layer) и имена (id)", en: "Layers (layer) and names (id)" },
    syntax: [
      "layer <N>",
      "id <name>"
    ],
    desc: {
      ru: "У любого элемента HUD и экрана: `layer` — порядок отрисовки (больше = выше, по умолчанию 0; при равных слоях — по порядку в скрипте). Элементы с отрицательным слоем в HUD рисуются под ванильным HUD. Предметы в слотах тоже подчиняются слоям: картинка со слоем выше перекроет предмет. `id` — имя элемента для `set value/text`, `show/hide/remove hud` (у `bar \"имя\"` имя задаётся сразу). Элементы без имени управляются через имя группы.",
      en: "On any HUD or screen element: `layer` is the drawing order (higher = on top, 0 by default; equal layers keep script order). HUD elements with a negative layer are drawn below the vanilla HUD. Items in slots follow layers too: an image on a higher layer covers the item. `id` names the element for `set value/text`, `show/hide/remove hud` (`bar \"name\"` sets it directly). Unnamed elements are controlled through the group name."
    },
    example: `# Многослойный индикатор: фон (1) -> полоса (2) -> рамка (3) -> текст (4)
bar "hp" value health size 80x8 anchor bottom at 0, -28 layer 2
image "example:textures/gui/bar_frame.png" size 84x12 anchor bottom at 0, -26 layer 3
text "HP" anchor bottom at 0, -38 layer 4 id hp_label`,
    since: "0.1.33", related: ["hud-create","screen-layout","eff-open-screen"]
  },
  {
    id: "hud-set-bar", category: "hud",
    name: { ru: "Значение и максимум полосы", en: "Bar value and max" },
    syntax: [
      "set value of bar \"<name>\" [for <target>] to <value>",
      "set progress of bar \"<name>\" [for <target>] to <value>",
      "set max of bar \"<name>\" [for <target>] to <value>"
    ],
    desc: {
      ru: "Меняет значение или максимум полосы: число, `{переменная}` или источник (`health`, `food`…). Без `for` — игроку из контекста. Клиенту уходит только изменение, и только если значение действительно поменялось.",
      en: "Changes a bar's value or max: a number, a `{variable}` or a source (`health`, `food`…). Without `for` it targets the context player. Only the change is sent, and only if the value actually changed."
    },
    example: `# Динамическое обновление значения и максимума полосы
set progress of bar "boss_hp" for all players to 75
set max of bar "coins_goal" for player to 200
set value of bar "coins_goal" for player to {coins::%player%}`,
    since: "0.1.33", related: ["hud-bar","hud-bar-sources","hud-set-text"]
  },
  {
    id: "hud-set-text", category: "hud",
    name: { ru: "Текст элемента HUD", en: "HUD element text" },
    syntax: ["set text of hud \"<name>\" [for <target>] to \"<text>\""],
    desc: {
      ru: "Меняет текст у `text`, `slot text` или надпись на полосе `bar`. `%player%` подставляется для игрока из контекста. Если в тексте есть `{переменная}`, элемент и дальше следит за ней. Текст без переменных эту связь снимает.",
      en: "Changes the text of a `text`, a `slot text` or the label on a `bar`. `%player%` is filled in for the context player. If the text contains a `{variable}`, the element keeps following it. Text without a variable drops that link."
    },
    example: `# Обновить текст элемента HUD по его id
set text of hud "coins_text" for player to "&eМонет: &f%{coins::%player%}%"
set text of hud "status" for all players to "&aИдёт раунд 2"`,
    since: "0.1.33", related: ["hud-set-bar","hud-layer"]
  },
  {
    id: "hud-show-hide", category: "hud",
    name: { ru: "Показать, скрыть, удалить HUD", en: "Show, hide, remove HUD" },
    syntax: [
      "show hud element \"<id>\" [for|to <target>]",
      "hide hud element \"<id>\" [for|from|to <target>]",
      "show hud \"<name>\" [to <target>]",
      "hide hud \"<name>\" [from <target>]",
      "remove hud \"<name>\" [from <target>]",
      "clear hud [for <target>]"
    ],
    desc: {
      ru: "Флаг `hidden` скрывает элемент при создании. Команды `show hud element` и `hide hud element` принимают ID элемента в кавычках. При `update hud` видимость уже созданного элемента сохраняется. `<имя>` — имя элемента или целой группы из `create hud`. `hide` прячет, но хранит (вернуть — `show`), `remove` удаляет насовсем, `clear hud` убирает весь свой HUD игрока (ванильные части не трогает).",
      en: "Use `hidden` to start hidden. Pass the quoted element ID to `show hud element` and `hide hud element`. Updating an existing element preserves its visibility. `<name>` is an element name or a whole group from `create hud`. `hide` hides but keeps it (bring it back with `show`), `remove` deletes it, `clear hud` removes all of the player's custom HUD (vanilla parts are not touched)."
    },
    example: `# Временно скрыть и вернуть HUD (не удаляя его)
hide hud "stats" from player
show hud "stats" to player

# Удалить группу или полностью очистить кастомный HUD
remove hud "boss" from all players
clear hud for player`,
    since: "0.1.33", related: ["hud-create","hud-vanilla"]
  },
  {
    id: "hud-vanilla", category: "hud",
    name: { ru: "Скрыть ванильный HUD", en: "Hide vanilla HUD" },
    syntax: [
      "hide vanilla <part> [for <target>]",
      "show vanilla <part> [for <target>]",
      "<part>: hotbar, vitals, health, food, armor, air, experience, mount_health, jump_bar, crosshair, effects, item_name, scoreboard, bossbar, player_list (tab), chat, debug (f3), sleep_fade, portal, vignette, spyglass, helmet, frostbite, resource_overlay, hud (all)"
    ],
    desc: {
      ru: "Прячет или возвращает стандартные элементы интерфейса Minecraft. Все доступные части и синонимы:\n• `hotbar` — панель быстрого доступа\n• `vitals` (`bars`, `status_bars` — **v1.4.0**) — сразу все статусные шкалы (`health`, `food`, `armor`, `air`, `experience`)\n• `health` (`hearts`, `health_bar`) — сердца здоровья\n• `food` (`hunger`, `food_level`) — голод\n• `armor` — иконки брони\n• `air` — пузырьки воздуха\n• `experience` (`xp`, `experience_bar`, `exp`) — шкала опыта\n• `mount_health` — здоровье транспорта/лошади\n• `jump_bar` — полоса прыжка лошади\n• `crosshair` — прицел по центру\n• `effects` (`potion_effects`, `potions`) — иконки зелий\n• `item_name` — всплывающее название предмета\n• `scoreboard` — правый скорборд\n• `bossbar` (`boss_bar`, `bossbars`) — полосы боссов\n• `player_list` (`tab`, `tab_list`) — ванильный список игроков по TAB (v1.3.3)\n• `chat` (`chat_panel`) — ванильная лента чата (v1.3.3)\n• `debug` (`f3`, `debug_text`, `debug_screen` — **v1.4.0**) — оверлей отладки F3\n• `sleep_fade` (`sleep`, `bed_fade` — **v1.4.0**) — затемнение сна\n• `portal` (`nether_portal` — **v1.4.0**) — фиолетовый оверлей портала\n• `vignette` (`vanilla_vignette` — **v1.4.0**) — ванильная виньетка\n• `spyglass` — рамка подзорной трубы; `helmet` (`pumpkin`) — тыква на голове; `frostbite` (`powder_snow`) — иней рыхлого снега (**v1.4.0**)\n• `resource_overlay` (`loading_overlay`, `download_overlay`, `resource_toast` — **v1.4.0**) — встроенная верхняя мини-карточка прогресса загрузки ресурсов ScriptCraft **и** ванильный красный экран перезагрузки Mojang (`LoadingOverlay` в игре полностью подавляется без мелькания в начале и в конце; НЕ затрагивается при `hide vanilla all`)\n• `hud` (`all`, `everything`) — весь ванильный HUD сразу (кроме `resource_overlay`).\nСостояние восстанавливается при перезаходе и автоматически сбрасывается при `/sc disable` скрипта.",
      en: "Hides or restores vanilla Minecraft HUD overlays. All parts & aliases:\n• `hotbar` — hotbar slots\n• `vitals` (`bars`, `status_bars` — **v1.4.0**) — shorthand for `health`, `food`, `armor`, `air`, and `experience` together\n• `health` (`hearts`, `health_bar`)\n• `food` (`hunger`, `food_level`)\n• `armor`\n• `air`\n• `experience` (`xp`, `experience_bar`, `exp`)\n• `mount_health`\n• `jump_bar`\n• `crosshair`\n• `effects` (`potion_effects`, `potions`)\n• `item_name`\n• `scoreboard`\n• `bossbar` (`boss_bar`, `bossbars`)\n• `player_list` (`tab`, `tab_list`) — vanilla TAB player list (v1.3.3)\n• `chat` (`chat_panel`) — vanilla chat overlay (v1.3.3)\n• `debug` (`f3`, `debug_text`, `debug_screen` — **v1.4.0**) — F3 debug overlay\n• `sleep_fade` (`sleep`, `bed_fade` — **v1.4.0**) — bed sleep fade overlay\n• `portal` (`nether_portal` — **v1.4.0**) — Nether portal overlay\n• `vignette` (`vanilla_vignette` — **v1.4.0**) — vanilla dark vignette\n• `spyglass` — spyglass scope; `helmet` (`pumpkin`) — carved pumpkin overlay; `frostbite` (`powder_snow`) — freezing frost overlay (**v1.4.0**)\n• `resource_overlay` (`loading_overlay`, `download_overlay`, `resource_toast` — **v1.4.0**) — ScriptCraft's built-in top-left resource download card **and** Mojang's vanilla red reload overlay (`LoadingOverlay` in-game is fully suppressed with zero red flash at start or finish; NOT hidden by `hide vanilla all`)\n• `hud` (`all`, `everything`) — all vanilla HUD at once (excluding `resource_overlay`).\nPersists across reconnects and resets automatically on `/sc disable`."
    },
    example: `# Скрыть отдельные части ванильного HUD
hide vanilla hotbar for player
hide vanilla health for player
hide vanilla food for player

# Скрыть всё сразу (например, для катсцены) и вернуть обратно
hide vanilla all for player
wait 5 seconds
show vanilla all for player`,
    since: "0.1.33", related: ["hud-hotbar","hud-show-hide"]
  },
  {
    id: "cmd-help", category: "commands",
    name: { ru: "/sc help", en: "/sc help" },
    syntax: [
      "/sc",
      "/sc help",
      "/scriptcraft ...",
      "/script ..."
    ],
    desc: {
      ru: "Открывает справку по командам мода. Используйте `/sc` или `/scriptcraft`. Псевдоним `/script` доступен, если его не занял другой мод. Для команд мода нужен уровень оператора 2.",
      en: "Show mod command help. Use `/sc` or `/scriptcraft`. The `/script` alias is available unless another mod has claimed it. Mod commands require operator level 2."
    },
    example: `/sc
/sc help
/scriptcraft help`,
    since: "0.1.0", related: ["cmd-reload","cmd-journal"]
  },
  {
    id: "cmd-journal", category: "commands",
    name: { ru: "Студия", en: "Studio" },
    syntax: ["F3 + `"],
    desc: {
      ru: "Окно мода. Его открывают и правят оператор или игрок с правом scriptcraft.studio. В конфиге studio.requireOp = false студия открыта всем. Клавиша не видна в «Управлении»: по умолчанию F3 и ` (на русской раскладке это Ё). Пока игрок не вышел с сервера, вкладки и размер окна помнятся; выход сбрасывает их. Главная по центру показывает крупный заголовок ScriptCraft, сменяющиеся фразы и модель скина ElgerElg. Журнал делится на активные ошибки и историю (перезагрузки, старые ошибки, уведомления). Прямо внутри **Журнала** и окна **Истории версий** можно выделять слова (2× клик), целые строки (3× клик или клик по номеру строки) и произвольные фрагменты текста (перетаскиванием ЛКМ или Shift+клик), прокручивать длинные строки по горизонтали (Shift+колесо) и копировать выделенное через `Ctrl+C`, кнопки копирования или ПКМ-меню (`Ctrl+A` выделяет всё). С **v1.4.9** все тост-уведомления корректно форматируют цветовые коды (`&0`–`&f`, `&#RRGGBB`, `<rgb(...)>`) с сохранением цвета при переносе строк, ошибки в Журнале раскрываются до 6 строк, а при сбое в любом визуальном редакторе Studio автоматически безопасно восстанавливается в редактор кода без блокировки открытия. Скрипт удаляется из меню «Файл» или с панели, после подтверждения. Закрытие вкладки с несохранённым текстом тоже спрашивает; закрытие всего окна ничего не спрашивает и оставляет вкладки на клиенте. Слева от имени вкладки карандаш, если текст отличается от последней сохранённой версии. Tab вставляет таб и рисуется тонкой палкой. Ctrl+Backspace стирает слово назад, Ctrl+Delete — вперёд, до пробела или отступа. Ctrl и стрелки переходят к соседнему слову. Колесо листает текст и не держит строку курсора. Alt и левая кнопка выделяют прямоугольник: набор и удаление идут в каждую строку. Уведомления растут по высоте текста и показывают серую полоску оставшегося времени. Клиент и сервер должны быть одной версии: протокол сети 12. Совместная правка studio.liveEdit по умолчанию выключена. Если её включить, в одном скрипте видны чужой курсор, выделение и набор, у курсора маленькая голова скина, а ник — при наведении на строку. Сохранение принимается только от последней копии: побеждает последнее сохранение или последняя принятая правка. По Ctrl+L или ПКМ в проводнике любой файл, папку, скрипт или ресурс можно заблокировать с гибкими тумблерами доступа: Просмотр, Копирование (Ctrl+C), Проводник (перемещение/вырезка/удаление/ПКМ) и Редактирование.",
      en: "Mod window for an operator or a player with the scriptcraft.studio permission. studio.requireOp = false opens it for everyone. The key is not listed in Controls: default is F3 and ` (the grave/tilde key above Tab). Tabs and the window size stay until the player leaves the server; logout clears them. Home centers a large ScriptCraft title, rotating phrases, and ElgerElg's skin model. The journal splits into active errors and a history of reloads, old errors, and notices. Directly inside both the **Journal** and the **Version History** modal, you can select individual words (double-click), full lines (triple-click or line-number click), and arbitrary ranges (LMB drag or Shift+click), scroll wide lines horizontally (Shift+wheel), and copy via `Ctrl+C`, dedicated copy buttons, or the right-click context menu (`Ctrl+A` selects all). Since **v1.4.9**, all toast notifications properly format color codes (`&0`–`&f`, `&#RRGGBB`, `<rgb(...)>`) across wrapped lines, Journal error details expand up to 6 lines, and any visual editor render failure safely recovers Studio to the Code Editor instead of blocking Studio from opening. A script is deleted from the File menu or the toolbar after a confirmation. Closing a tab with unsaved text also asks; closing the whole window does not ask and keeps the tabs on the client. A pencil sits left of a tab name when the text differs from the last saved copy. Tab inserts a tab drawn as a thin bar. Ctrl+Backspace deletes the word backward, Ctrl+Delete forward, up to a space or indent. Ctrl and the arrow keys jump to the next word. The wheel scrolls the text and does not pin the cursor line. Alt and the left button select a rectangle: typing and deleting apply to every line. Notices grow with the text and show a gray bar of the time left. Client and server must be the same version: the network protocol is 12. Shared editing, studio.liveEdit, is off by default. When it is on, the same script shows the other person's caret, selection and typing, a small skin head at the caret, and the name when the line is hovered. A save is accepted only from the latest copy: the last save or the last accepted edit wins. Using Ctrl+L or right-click in the Explorer, any file, folder, script, or resource can be locked with granular ON/OFF access toggles: View content, Copy (Ctrl+C), Explorer actions (move/cut/delete/RMB copy), and Editing."
    },
    example: `F3 + \``,
    since: "0.2.2", related: ["cmd-reload","cfg-studioLiveEdit","cfg-studioRequireOp"]
  },
  {
    id: "cmd-reload", category: "commands",
    name: { ru: "/sc reload", en: "/sc reload" },
    syntax: [
      "/sc reload",
      "/sc reload config",
      "/sc reload resources",
      "/sc reload <script>"
    ],
    desc: {
      ru: "`/sc reload` перечитывает `config.toml`, `scriptcraft/resources` и все скрипты. `config` и `resources` — не имена скриптов: первое перечитывает только конфиг, второе — только ресурсы. `/sc reload <скрипт>` перезагружает один файл. Аргументы своих команд (`<player>`, `[text]` и остальные) собираются заново. Ошибки — в журнале (F3 + `). С **v1.4.9** сообщения об ошибках парсера и рантайма стали заметно подробнее: указывают проблемный фрагмент, предлагают близкое правильное слово при опечатках команд/опций/якорей и показывают `файл:строка` прямо в цветных тост-уведомлениях.",
      en: "`/sc reload` rereads `config.toml`, `scriptcraft/resources` and every script. `config` and `resources` are not script names: the first rereads only the config, the second only resources. `/sc reload <script>` reloads one file. Arguments of script commands (`<player>`, `[text]` and the rest) are built again. Errors are in the journal (F3 + `). Since **v1.4.9**, parser and runtime error diagnostics are much clearer: they highlight the offending snippet, suggest the closest valid keyword/option/anchor on typos, and show `file:line` directly in colored toast notifications."
    },
    example: `# Перезагрузить всё (конфиг, ресурсы, все скрипты)
/sc reload

# Перезагрузить только конфиг или только ресурсы
/sc reload config
/sc reload resources

# Перезагрузить один конкретный скрипт
/sc reload menu`,
    since: "0.1.0", related: ["cmd-list","cmd-disable"]
  },
  {
    id: "cmd-disable", category: "commands",
    name: { ru: "/sc enable | disable", en: "/sc enable | disable" },
    syntax: [
      "/sc disable <script>",
      "/sc enable <script>"
    ],
    desc: {
      ru: "`disable` выгружает скрипт и переименовывает файл в `-имя.sc`; `enable` возвращает имя и загружает (срабатывает `on load:`). При `disable` срабатывает `on unload:`, а HUD-группы и спрятанные ванильные части этого скрипта убираются у всех игроков. Команды выключенного скрипта остаются в списке до перезапуска и отвечают «выключена».",
      en: "`disable` unloads the script and renames the file to `-name.sc`; `enable` renames it back and loads it (fires `on load:`). `disable` fires `on unload:` and removes this script's HUD groups and hidden vanilla parts for all players. Commands of a disabled script stay registered until restart and reply “disabled”."
    },
    example: `# Выключить скрипт (переименует menu.sc -> -menu.sc и вызовет on unload)
/sc disable menu

# Включить обратно (вызовет on load)
/sc enable menu`,
    since: "0.1.0", related: ["cmd-reload","event-load","event-unload"]
  },
  {
    id: "cmd-list", category: "commands",
    name: { ru: "/sc list", en: "/sc list" },
    syntax: ["/sc list"],
    desc: {
      ru: "Загруженные и выключенные скрипты, команды, число переменных и ошибок.",
      en: "Loaded and disabled scripts, commands, variable and error counts."
    },
    example: `# Показать список всех скриптов, команд, переменных и ошибок
/sc list`,
    since: "0.1.0", related: ["cmd-reload"]
  },
  {
    id: "cmd-ids", category: "commands",
    name: { ru: "/sc ids", en: "/sc ids" },
    syntax: ["/sc ids"],
    desc: {
      ru: "Показать id каждого `define`: «настоящий id» (зарегистрирован при запуске) или временный слот до перезапуска: `mypack:crystal_block -> scriptcraft:dyn_block_0`. Id слота виден в F3, нужен в датапаках из папки мира; в командах можно писать id скрипта — сервер подставит слот.",
      en: "Show each `define`'s id: «real id» (registered at startup) or a temporary slot until a restart: `mypack:crystal_block -> scriptcraft:dyn_block_0`. A slot id shows in F3 and is needed in world datapacks; commands accept the script id — the server substitutes the slot."
    },
    example: `# Показать реальные и динамические id всех define block / define item
/sc ids`,
    since: "0.1.7", related: ["struct-define-block","struct-define-item","cmd-give"]
  },
  {
    id: "cmd-give", category: "commands",
    name: { ru: "/sc give", en: "/sc give" },
    syntax: ["/sc give <players> <id> [amount]"],
    desc: {
      ru: "Выдать блок или предмет по id скрипта (`mypack:crystal_block`, короткий `energy_core`) или любой обычный предмет. В отличие от ванильной `/give` (она с 0.1.8 тоже принимает `mypack:crystal_block`), понимает короткий id и подсказывает id скриптов при наборе. Количество от 1 до 2304, по умолчанию 1. Если инвентарь полон, предмет падает рядом.",
      en: "Give a block or item by its script id (`mypack:crystal_block`, short `energy_core`) or any regular item. Unlike vanilla `/give` (which also accepts `mypack:crystal_block` since 0.1.8), it understands short ids and suggests script ids while typing. The amount ranges from 1 to 2304 and defaults to 1. If the inventory is full, the item drops nearby."
    },
    example: `# Выдать свой блок или предмет по полному или короткому id
/sc give @s mypack:crystal_block 4
/sc give @a plasma_pickaxe 1`,
    since: "0.1.7", related: ["cmd-ids","struct-define-block"]
  },
  {
    id: "cmd-summon", category: "commands",
    name: { ru: "/sc summon и /sc spawn", en: "/sc summon and /sc spawn" },
    syntax: ["/sc summon <id> [x y z]", "/sc spawn <id> [x y z]"],
    desc: {
      ru: "Призывает 3D-моба из загруженного `define entity`. Обе команды требуют уровень оператора 2. Нажмите Tab, чтобы выбрать ID. Если имена совпадают в нескольких наборах, указывайте полный ID с пространством имён. Без координат моб появится в точке выполнения команды. Относительные координаты `~ ~ ~3` смещают его на три блока по оси Z. Для примера загрузите скрипт с сущностью `gecko:cyber_guardian`.",
      en: "Summon a 3D mob from a loaded `define entity`. Both commands require operator level 2. Press Tab to choose an ID. Use a namespaced ID when multiple packs share a name. The mob appears at the command source unless you provide coordinates. Relative coordinates `~ ~ ~3` move it three blocks along the Z axis. Load a script defining `gecko:cyber_guardian` to try the example."
    },
    example: `/sc summon gecko:cyber_guardian ~ ~ ~3
/sc spawn gecko:cyber_guardian`,
    since: "0.9.9", related: ["define-entity","eff-geo-entity","cmd-help"]
  },
  {
    id: "cmd-relight", category: "commands",
    name: { ru: "/sc relight", en: "/sc relight" },
    syntax: [
      "/sc relight",
      "/sc relight <radius>",
      "/sc relight all"
    ],
    desc: {
      ru: "Полностью пересчитывает небесный (`SkyLight`) и блочный (`BlockLight`) свет вместе с картой перекрытий `ChunkSkyLightSources` в уже загруженных чанках текущего измерения (вычищает залипший `15 sky` под крышами через ванильный `checkBlock` — тот же эффект, что переустановка потолка через WorldEdit, но без изменения блоков), сохраняет исправленный свет на диск (`.mca`) и мгновенно рассылает `ClientboundLightUpdatePacket` игрокам. Тот же плавный пересчёт автоматически запускается и при `/sc reload` / `/sc reload resources` для всех загруженных чанков с кастомными блоками. Без аргументов пересчитывает квадрат радиусом `8` чанков вокруг вас; можно указать радиус `1..24` или `all` для всех загруженных чанков мира.",
      en: "Fully recalculates both `SkyLight` and `BlockLight` along with `ChunkSkyLightSources` on already-loaded chunks in the current dimension (clears stale `15 sky` beneath roofs via vanilla `checkBlock` — the exact same effect as breaking & restoring ceilings with WorldEdit without touching any blocks), marks them unsaved so the fixed lighting persists to `.mca` chunk files, and immediately broadcasts `ClientboundLightUpdatePacket` to tracking players. The same smooth relight also runs automatically on `/sc reload` and `/sc reload resources` across loaded chunks containing custom blocks. Defaults to radius `8` chunks around you; accepts `1..24` or `all` for every loaded chunk in the dimension."
    },
    example: `# Пересчитать свет в радиусе 8 чанков вокруг вас
/sc relight

# Пересчитать свет в радиусе 12 чанков
/sc relight 12

# Пересчитать свет во всех загруженных чанках текущего измерения
/sc relight all`,
    since: "1.5.9", related: ["struct-define-block","struct-dynamic-blocks","cmd-reload"]
  },
  {
    id: "cmd-effect-commands", category: "commands",
    name: { ru: "Эффект-команды в чате ?...", en: "Chat effect commands ?..." },
    syntax: ["?<script line>", "?= <expression>"],
    desc: {
      ru: "Сообщение в чате, начинающееся с токена (по умолчанию `?`), выполняется как одна строка скрипта от имени написавшего. Запись `?= health of player` выполняет `send health of player`. На новом сервере включено. Если в конфиге уже стоит `enableEffectCommands = false`, `?` молчит, пока это не сменить и не сделать `/sc reload config`. На гибриде чат читается и через Bukkit. Право `scriptcraft.effectcommands` проверяет LuckPerms (мод или плагин) и Forge. Блоки (`if`, `loop`, `open screen`) не поддерживаются; пустая цель — сообщение «Нет целей».",
      en: "A chat message starting with the token (`?` by default) runs as one script line on behalf of the sender. Use `?= health of player` as shorthand for `send health of player`. It is enabled on new servers. If the config already has `enableEffectCommands = false`, `?` stays quiet until that is changed and `/sc reload config` is run. On a hybrid, chat is also read through Bukkit. The node `scriptcraft.effectcommands` is checked in LuckPerms (mod or plugin) and Forge. Blocks (`if`, `loop`, `open screen`) are not supported; an empty target replies “No targets”."
    },
    example: `# Быстрое выполнение одной строки скрипта прямо из чата
?heal player
?set time to day
?send title "&aТест" to all players
?give @a[distance=..20] diamond 1`,
    since: "0.1.2", related: ["cfg-enableEffectCommands","cfg-effectCommandToken","cfg-effectCommandsRequireOp"]
  },
  {
    id: "cfg-language", category: "config",
    name: { ru: "general.language", en: "general.language" },
    syntax: [
      "language = \"en\"",
      "language = \"ru\""
    ],
    desc: {
      ru: "Язык сообщений мода, журнала и уведомлений. По умолчанию `\"en\"`. Меняется после `/sc reload config`.",
      en: "Language of mod messages, the journal and notices. Default `\"en\"`. Applies after `/sc reload config`."
    },
    example: `[general]
	language = "ru"   # "ru" или "en"`,
    since: "0.1.0", related: []
  },
  {
    id: "cfg-enableTemporaryVariables", category: "config",
    name: { ru: "general.enableTemporaryVariables", en: "general.enableTemporaryVariables" },
    syntax: ["enableTemporaryVariables = true"],
    desc: {
      ru: "Переменные `{-имя}` живут только в памяти. При `false` сохраняются, как обычные. По умолчанию `true`.",
      en: "`{-name}` variables live in memory only. With `false` they are saved like normal ones. Default `true`."
    },
    example: `[general]
	enableTemporaryVariables = true`,
    since: "0.1.0", related: ["expr-temp-variable"]
  },
  {
    id: "cfg-variablesSaveIntervalSeconds", category: "config",
    name: { ru: "general.variablesSaveIntervalSeconds", en: "general.variablesSaveIntervalSeconds" },
    syntax: ["variablesSaveIntervalSeconds = 300"],
    desc: {
      ru: "Как часто автосохранять переменные, 10–86400 секунд (и при остановке сервера). По умолчанию 300.",
      en: "How often variables are autosaved, 10–86400 s (and on server stop). Default 300."
    },
    example: `[general]
	variablesSaveIntervalSeconds = 300   # автосохранение каждые 5 минут`,
    since: "0.1.0", related: ["expr-variable"]
  },
  {
    id: "cfg-variableBackups", category: "config",
    name: { ru: "general.variableBackups", en: "general.variableBackups" },
    syntax: ["variableBackups = 5"],
    desc: {
      ru: "Сколько резервных копий `variables-ГГГГММДД-ЧЧММСС.json` хранить (делаются при старте сервера), 0–100, 0 — не делать.",
      en: "How many `variables-YYYYMMDD-HHMMSS.json` backups to keep (made at server start), 0–100, 0 = none."
    },
    example: `[general]
	variableBackups = 5   # 0 — не создавать резервные копии`,
    since: "0.1.2", related: ["expr-variable"]
  },
  {
    id: "cfg-maxScriptSteps", category: "config",
    name: { ru: "general.maxScriptSteps", en: "general.maxScriptSteps" },
    syntax: ["maxScriptSteps = 10000"],
    desc: {
      ru: "Максимум действий за один запуск скрипта (100–10 000 000). Защита от зависаний.",
      en: "Max actions per script run (100–10,000,000). Protects against hangs."
    },
    example: `[general]
	maxScriptSteps = 10000   # от 100 до 10000000`,
    since: "0.1.0", related: ["struct-loop"]
  },
  {
    id: "cfg-maxScriptMillis", category: "config",
    name: { ru: "general.maxScriptMillis", en: "general.maxScriptMillis" },
    syntax: ["maxScriptMillis = 50"],
    desc: {
      ru: "Максимум миллисекунд на один запуск скрипта (1–10000).",
      en: "Max milliseconds per script run (1–10000)."
    },
    example: `[general]
	maxScriptMillis = 50   # максимум мс на один запуск (1..10000)`,
    since: "0.1.0", related: ["cfg-maxScriptSteps"]
  },
  {
    id: "cfg-logScriptLoadTimes", category: "config",
    name: { ru: "general.logScriptLoadTimes", en: "general.logScriptLoadTimes" },
    syntax: ["logScriptLoadTimes = false"],
    desc: {
      ru: "Писать в лог время загрузки скриптов.",
      en: "Log how long script loading takes."
    },
    example: `[general]
	logScriptLoadTimes = true`,
    since: "0.1.0", related: []
  },
  {
    id: "cfg-allowCommandEffects", category: "config",
    name: { ru: "general.allowCommandEffects", en: "general.allowCommandEffects" },
    syntax: ["allowCommandEffects = true"],
    desc: {
      ru: "Разрешить `execute console command` и `make ... execute command`. По умолчанию `true`.",
      en: "Allow `execute console command` and `make ... execute command`. Default `true`."
    },
    example: `[general]
	allowCommandEffects = true   # false запретит execute console command`,
    since: "0.1.2", related: ["eff-console-command","eff-player-command"]
  },
  {
    id: "cfg-targetedPlayerRange", category: "config",
    name: { ru: "general.targetedPlayerRange", en: "general.targetedPlayerRange" },
    syntax: ["targetedPlayerRange = 50"],
    desc: {
      ru: "Дальность `targeted player` / `%targeted%`, 1–256 блоков. По умолчанию 50.",
      en: "Range of `targeted player` / `%targeted%`, 1–256 blocks. Default 50."
    },
    example: `[general]
	targetedPlayerRange = 50   # дальность луча в блоках (1..256)`,
    since: "0.1.2", related: ["target-targeted","ph-targeted"]
  },
  {
    id: "cfg-syncResourcesToClients", category: "config",
    name: { ru: "resources.syncResourcesToClients", en: "resources.syncResourcesToClients" },
    syntax: ["syncResourcesToClients = true"],
    desc: {
      ru: "Отправлять `scriptcraft/resources/assets` игрокам через сетевой канал мода (без ресурспака). При выходе с сервера (v1.3.8+) все загруженные серверные ресурсы (включая заменённые ассеты `minecraft:`) автоматически выгружаются обратно в обычные ванильные. В **v1.3.9** каждый сервер и одиночная игра хранятся в изолированном кэше (`scriptcraft/cache/servers/<ip>/`) с регистронезависимой проверкой на Windows, защитой кэша на лобби-серверах прокси и локальным переносом существующего кэша без повторного скачивания.",
      en: "Send `scriptcraft/resources/assets` to players through the mod's network channel (no resource pack prompt). On disconnect (v1.3.8+), all server resources — including overridden `minecraft:` assets — are automatically unloaded back to vanilla. In **v1.3.9**, each server and singleplayer world uses an isolated cache folder (`scriptcraft/cache/servers/<ip>/`) with case-insensitive Windows validation, proxy lobby empty-manifest protection, and zero-download migration from legacy cache."
    },
    example: `[resources]
	syncResourcesToClients = true`,
    since: "0.1.2", related: ["cmd-reload"]
  },
  {
    id: "cfg-maxResourceSizeMb", category: "config",
    name: { ru: "resources.maxResourceSizeMb", en: "resources.maxResourceSizeMb" },
    syntax: ["maxResourceSizeMb = 256"],
    desc: {
      ru: "Максимальный общий размер синхронизируемых ресурсов, 1–2048 МБ. Задаётся в серверном `config.toml` и автоматически передаётся клиентам в манифесте — игрокам не нужно менять свой локальный конфиг.",
      en: "Max total synced resource size, 1–2048 MB. Configured in the server's `config.toml` and sent automatically to clients in the manifest — players do not need to edit their local config."
    },
    example: {
      ru: `[resources]
	maxResourceSizeMb = 256   # лимит в МБ (1..2048, берётся с сервера)`,
      en: `[resources]
	maxResourceSizeMb = 256   # limit in MB (1..2048, synced from server)`
    },
    since: "0.1.2", related: ["cfg-syncResourcesToClients"]
  },
  {
    id: "cfg-resourceChunkSizeKb", category: "config",
    name: { ru: "resources.resourceChunkSizeKb", en: "resources.resourceChunkSizeKb" },
    syntax: ["resourceChunkSizeKb = 256"],
    desc: {
      ru: "Размер одного сетевого куска, 16–900 КБ.",
      en: "Size of one network chunk, 16–900 KB."
    },
    example: `[resources]
	resourceChunkSizeKb = 256   # размер чанка в КБ (16..900)`,
    since: "0.1.2", related: ["cfg-syncResourcesToClients"]
  },
  {
    id: "cfg-enableEffectCommands", category: "config",
    name: { ru: "effectCommands.enableEffectCommands", en: "effectCommands.enableEffectCommands" },
    syntax: ["enableEffectCommands = true"],
    desc: {
      ru: "Включить эффект-команды в чате (`?heal player`). На новом сервере включено. Уже записанный конфиг со значением `false` сам не меняется.",
      en: "Enable chat effect commands (`?heal player`). On for a new server. An existing config that says `false` is not changed by itself."
    },
    example: `[effectCommands]
	enableEffectCommands = true`,
    since: "0.1.2", related: ["cmd-effect-commands"]
  },
  {
    id: "cfg-effectCommandToken", category: "config",
    name: { ru: "effectCommands.effectCommandToken", en: "effectCommands.effectCommandToken" },
    syntax: ["effectCommandToken = \"?\""],
    desc: {
      ru: "С чего начинается эффект-команда: до 8 символов, не `/`.",
      en: "Prefix of effect commands: up to 8 characters, not `/`."
    },
    example: `[effectCommands]
	effectCommandToken = "?"   # любой префикс до 8 символов, кроме "/"`,
    since: "0.1.2", related: ["cmd-effect-commands"]
  },
  {
    id: "cfg-effectCommandsRequireOp", category: "config",
    name: { ru: "effectCommands.effectCommandsRequireOp", en: "effectCommands.effectCommandsRequireOp" },
    syntax: ["effectCommandsRequireOp = true"],
    desc: {
      ru: "Без мода прав эффект-команды только у операторов (уровень 2). `false` — у всех игроков (опасно).",
      en: "Without a permissions mod, effect commands are for operators (level 2) only. `false` = every player (dangerous)."
    },
    example: `[effectCommands]
	effectCommandsRequireOp = true`,
    since: "0.1.2", related: ["cmd-effect-commands"]
  },
  {
    id: "cfg-studioLiveEdit", category: "config",
    name: { ru: "studio.liveEdit", en: "studio.liveEdit" },
    syntax: ["liveEdit = false", "liveEdit = true"],
    desc: {
      ru: "Чтобы работать над одним скриптом вместе, в секции `[studio]` файла `scriptcraft/config.toml` на сервере задайте `liveEdit = true` и выполните `/sc reload config`. По умолчанию совместное редактирование отключено. Установите одинаковую версию мода на сервере и клиентах.\n\nРедакторы с доступом к Studio видят курсоры, выделения и изменения друг друга. У курсора видна голова игрока, а при наведении на строку — его имя. Сервер принимает сохранение только для актуальной копии файла. Если копия устарела, сервер пришлёт текущую версию.",
      en: "To edit the same script together, set `liveEdit = true` in the `[studio]` section of the server’s `scriptcraft/config.toml` file and run `/sc reload config`. Live editing is off by default. Use the same mod version on the server and clients.\n\nEditors with Studio access see each other’s carets, selections and edits. Each caret shows a player head. Hover over a line to see the name. The server only accepts saves based on the latest revision and returns the current file if your copy is stale."
    },
    example: `[studio]
	liveEdit = true   # совместное редактирование в реальном времени`,
    since: "0.4.7", related: ["cmd-journal","cfg-studioRequireOp"]
  },
  {
    id: "cfg-studioRequireOp", category: "config",
    name: { ru: "studio.requireOp", en: "studio.requireOp" },
    syntax: ["requireOp = true"],
    desc: {
      ru: "Кто открывает и правит студию. Узел права — `scriptcraft.studio` (его видно в LuckPerms после `/sc reload`, мод или плагин). `true` (по умолчанию): операторы и те, кому выдано это право. `false`: любой игрок. Уже записанный конфиг получает ключ при следующей загрузке, пока его нет — студия остаётся у операторов.",
      en: "Who may open and edit the studio. The node is `scriptcraft.studio` (LuckPerms lists it after `/sc reload`, mod or plugin). `true` (default): operators and anyone granted the node. `false`: every player. An existing config gains the key on the next load; until then the studio stays with operators."
    },
    example: `[studio]
	requireOp = true   # true: OP или право scriptcraft.studio; false: все`,
    since: "0.4.7", related: ["cmd-journal","cfg-studioLiveEdit"]
  },
  {
    id: "event-kill", category: "events",
    name: { ru: "Убийство сущности / игрока", en: "Entity / player kill" },
    syntax: [
      "on kill:",
      "on entity death:"
    ],
    desc: {
      ru: "Срабатывает, когда игрок убивает моба или другого игрока. Плейсхолдеры: `%victim%` — ник убитого игрока или id моба (`minecraft:zombie`, `minecraft:creeper`), `%attacker%` — убийца, `%cause%` — причина смерти.\nОтмена сохраняет жизнь жертве. Если отменён `on death`, `on kill` не вызывается.",
      en: "Fires when a player kills a mob or another player. Placeholders: `%victim%` — killed player name or mob id (`minecraft:zombie`, `minecraft:creeper`), `%attacker%` — killer, `%cause%` — cause.\nCancellation keeps the victim alive. Cancelling `on death` skips `on kill`."
    },
    example: `# Награда за убийство мобов
on kill:
	if %victim% is "minecraft:zombie" or "minecraft:skeleton":
		add 5 to {coins::%player%}
		send action bar "&a+5 монет за %victim%" to player
	else if %victim% is "minecraft:ender_dragon":
		broadcast "&5&l%player% победил Дракона Края!"`,
    since: "0.5.3", related: ["eff-cancel","event-attack","event-death"]
  },
  {
    id: "event-attack", category: "events",
    name: { ru: "Атака сущности", en: "Attack entity" },
    syntax: [
      "on attack:",
      "on hit:"
    ],
    desc: {
      ru: "Срабатывает при ударе игрока по мобу или другому игроку. Можно отменить (`cancel event`). Плейсхолдеры: `%victim%` (id моба или ник игрока), `%attacker%`.",
      en: "Fires when a player hits a mob or another player. Cancelable (`cancel event`). Placeholders: `%victim%` (mob id or player name), `%attacker%`."
    },
    example: `# Защита мирных жителей от ударов
on attack:
	if %victim% is "minecraft:villager" or "minecraft:iron_golem":
		cancel event
		send "&cЖителей бить нельзя!" to player

# Огненный меч поджигает и добавляет частицы
on attack:
	if player is holding diamond_sword:
		spawn particle crit at player count 10 speed 0.1`,
    since: "0.5.3", related: ["event-kill","event-damage"]
  },
  {
    id: "event-shoot", category: "events",
    name: { ru: "Выстрел из лука", en: "Bow shoot" },
    syntax: [
      "on shoot:",
      "on bow shoot:"
    ],
    desc: {
      ru: "Срабатывает при выстреле из лука. Можно отменить. Плейсхолдер: `%projectile%`.",
      en: "Fires when shooting a bow. Cancelable. Placeholder: `%projectile%`."
    },
    example: `# Огненные частицы при выстреле из лука
on shoot:
	spawn particle flame at player count 12 speed 0.05
	play sound entity.blaze.shoot to player with volume 0.5 pitch 1.4

# Запрет стрельбы в мирной зоне
on shoot:
	if {-peaceful::%player%} is true:
		cancel event
		send "&cСтрельба здесь запрещена!" to player`,
    since: "0.5.3", related: ["event-projectile-hit"]
  },
  {
    id: "event-projectile-hit", category: "events",
    name: { ru: "Попадание снаряда", en: "Projectile hit" },
    syntax: ["on projectile hit:"],
    desc: {
      ru: "Срабатывает при попадании снаряда игрока в блок или сущность. Плейсхолдеры: `%projectile%`, `%victim%`, `%block%`, `%x%`, `%y%`, `%z%`.",
      en: "Fires when a player's projectile hits a block or entity. Placeholders: `%projectile%`, `%victim%`, `%block%`, `%x%`, `%y%`, `%z%`."
    },
    example: `# Взрывные стрелы
on projectile hit:
	if %projectile% is "minecraft:arrow":
		create safe explosion at %x% %y% %z% with power 2
		spawn particle flame at %x% %y% %z% count 20 speed 0.1

# Телепорт по попаданию снежка
on projectile hit:
	if %projectile% is "minecraft:snowball":
		teleport player to %x% %y% %z%`,
    since: "0.5.3", related: ["event-shoot","eff-explosion"]
  },
  {
    id: "event-consume", category: "events",
    name: { ru: "Употребление еды / зелья", en: "Consume item" },
    syntax: [
      "on consume:",
      "on eat:",
      "on drink:"
    ],
    desc: {
      ru: "Срабатывает, когда игрок доедает еду или допивает зелье. Плейсхолдер: `%item%`.\n`cancel event` прерывает завершение до расходования предмета и применения эффекта.",
      en: "Fires when a player finishes eating or drinking. Placeholder: `%item%`.\n`cancel event` stops completion before the item is consumed or its effects apply."
    },
    example: `# Бонус после еды
on consume:
	if %item% is "minecraft:golden_apple":
		send "&6Золотое яблоко дало ускорение!" to player
		give player effect speed for 15 seconds level 2
	else if %item% is "example:energy_drink":
		give player effect haste for 30 seconds level 1`,
    since: "0.5.3", related: ["eff-cancel","event-craft"]
  },
  {
    id: "event-craft", category: "events",
    name: { ru: "Крафт предмета", en: "Craft item" },
    syntax: ["on craft:"],
    desc: {
      ru: "Срабатывает при крафте предмета. Плейсхолдеры: `%item%`, `%amount%`.\nЕсли обработчики содержат отмену, проверка идёт при попытке взять результат из стандартного слота крафта. Shift-клик проверяется один раз, `%amount%` — размер одного результата.",
      en: "Fires when a player crafts an item. Placeholders: `%item%`, `%amount%`.\nWith cancellation in a handler the check runs before taking a standard crafting result. Shift-click is checked once. `%amount%` is the size of one result."
    },
    example: `# Опыт и уведомление за крафт
on craft:
	give 5 xp to player
	if %item% is "minecraft:diamond_sword":
		broadcast "&b%player% скрафтил алмазный меч!"`,
    since: "0.5.3", related: ["eff-cancel","event-consume"]
  },
  {
    id: "event-fish", category: "events",
    name: { ru: "Рыбалка", en: "Fishing" },
    syntax: ["on fish:"],
    desc: {
      ru: "Срабатывает при вылавливании предмета удочкой. Можно отменить. Плейсхолдер: `%item%`.",
      en: "Fires when catching an item with a fishing rod. Cancelable. Placeholder: `%item%`."
    },
    example: `# Бонус при удачной рыбалке
on fish:
	add 3 to {coins::%player%}
	send action bar "&bУлов: %item% &a(+3 монеты)" to player
	chance of 10%:
		give player emerald 1
		send "&aБонусный изумруд за удачную рыбалку!" to player`,
    since: "0.5.3", related: []
  },
  {
    id: "event-sneak", category: "events",
    name: { ru: "Приседание (Shift)", en: "Toggle sneak" },
    syntax: [
      "on sneak:",
      "on toggle sneak:"
    ],
    desc: {
      ru: "`%sneaking%` равно `true` при попытке присесть и `false` при отпускании. Запрет блокирует приседание на клиенте. Встать можно всегда.",
      en: "`%sneaking%` is `true` on an attempt to sneak and `false` on release. A restriction blocks sneaking on the client. Releasing is always allowed."
    },
    example: `# Невидимость при приседании с кольцом
on sneak:
	if %sneaking% is "true":
		if player is holding gold_nugget:
			give player effect invisibility for 5 seconds
	else:
		remove effect invisibility from player`,
    since: "0.5.3", related: ["eff-cancel","event-sprint","event-jump"]
  },
  {
    id: "event-sprint", category: "events",
    name: { ru: "Бег (Sprint)", en: "Toggle sprint" },
    syntax: [
      "on sprint:",
      "on toggle sprint:"
    ],
    desc: {
      ru: "Начало или попытка бега даёт `%sprinting%` = `true`, остановка — `false`. Клиент проверяет запрет при каждой попытке старта, включая удержание клавиши, двойное нажатие вперёд и переназначенную клавишу. Если условие стало истинным на бегу, спринт прекращается. Отпускание всегда разрешено. Для передышки установите переменную до запрета и удалите её по таймеру.",
      en: "A start or attempt sets `%sprinting%` to `true`, stopping sets it to `false`. The client checks every start, including held or rebound controls and double-tapping forward. A restriction that takes effect mid-run stops the sprint. Release is always allowed. For cooldowns set a flag and clear it on a timer."
    },
    example: `# Частицы под ногами при беге
on sprint:
	if %sprinting% is "true":
		spawn particle cloud at player count 6 speed 0.02

# Запрет бега, если игрок ранен
on sprint:
	if %sprinting% is "true" and health of player <= 4:
		cancel event
		send action bar "&cСлишком мало здоровья для бега!" to player`,
    since: "0.5.3", related: ["eff-cancel","event-sneak","event-walk","event-jump"]
  },
  {
    id: "event-walk", category: "events",
    name: { ru: "Ходьба (Walk / Walking / Moving)", en: "Walk / Walking / Moving" },
    syntax: [
      "on walk:",
      "on toggle walk:",
      "on walking:",
      "<target|entity> is [not] walking | walk | moving",
      "walking of <target|entity>  |  moving of <target|entity>"
    ],
    desc: {
      ru: "Срабатывает, когда игрок начинает или перестаёт идти обычной ходьбой (не бежит в `sprinting`, не летит, не плывёт и не сидит в транспорте). Внутри события доступны плейсхолдеры `%walking%` (`true`/`false`) и `%moving%` (`true`/`false`), а также поддерживается `cancel event` при старте ходьбы.\n• Условия `<target|entity> is [not] walking` (алиас `walk`) и `<target|entity> is [not] moving` работают для игроков и любых сущностей/мобов (включая устойчивость к 1-тиковому сетевому джиттеру).\n• Выражения `walking of <target>` и `moving of <target>` (плюс притяжательные `player's walking` / `player's moving`), а также `%target_walking%` и `%target_moving%` в Look-HUD и `on look at`.",
      en: "Fires whenever a player starts or stops normal walking (moving horizontally without sprinting, flying, swimming, or riding). Exposes `%walking%` (`true`/`false`) and `%moving%` (`true`/`false`) placeholders and supports `cancel event` on walk start.\n• Conditions `<target|entity> is [not] walking` (alias `walk`) and `<target|entity> is [not] moving` work on both players and entities/mobs (with 2-tick network jitter smoothing).\n• Expressions `walking of <target>` and `moving of <target>` (including possessive `player's walking` / `player's moving`), plus `%target_walking%` and `%target_moving%` in Look-HUD and `on look at`."
    },
    example: {
      ru: `# Реакция на начало и остановку ходьбы
on walk:
	if %walking% is "true":
		send actionbar "&aВы идёте шагом" to player
	else:
		send actionbar "&7Вы остановились" to player

# Проверка в любой команде или цикле
every 10 ticks:
	loop all players:
		if loop-player is walking:
			spawn particle dust at loop-player count 2`,
      en: `# React to starting and stopping normal walking
on walk:
	if %walking% is "true":
		send actionbar "&aWalking" to player
	else:
		send actionbar "&7Stopped walking" to player

# Check in any command or periodic loop
every 10 ticks:
	loop all players:
		if loop-player is walking:
			spawn particle dust at loop-player count 2`
    },
    since: "1.5.8", related: ["event-sprint","event-sneak","event-move","cond-player"]
  },
  {
    id: "event-jump", category: "events",
    name: { ru: "Прыжок", en: "Player jump" },
    syntax: ["on jump:"],
    desc: {
      ru: "Клиент с активным запретом подавляет ввод прыжка и автопрыжок до отрыва от земли. Удержание кнопки не обходит запрет. Для сложных условий, которые нельзя вычислить заранее, остаётся серверная коррекция.",
      en: "An active client restriction suppresses jump input and auto-jump before takeoff. Holding the button cannot bypass it. Conditions that cannot be computed in advance rely on server correction."
    },
    example: `# Супер-прыжок на арене
on jump:
	if {-superjump::%player%} is true:
		push player upwards with force 1.1
		spawn particle cloud at player count 8

# Запрет прыжков при заморозке
on jump:
	if {-frozen::%player%} is true:
		cancel event`,
    since: "0.5.3", related: ["eff-cancel","eff-push", "event-move"]
  },
  {
    id: "event-look-at", category: "events",
    name: {
      ru: "Взгляд на цель без лагов (on look at / on look away)",
      en: "Zero-Lag Look Events (on look at / on look away)"
    },
    syntax: [
      "on look at:",
      "on look at <block|player|entity|npc|any> [\"<filter>\"] [range <R>]:",
      "on look at location <X> <Y> <Z> [radius <r>] [range <R>]:",
      "on look away [from <block|player|entity|npc|location|any> [\"<filter>\"]]:",
      "<player> is [not] looking at <block|player|entity|npc|any> [\"<filter>\"] [range <R>]",
      "<player> is [not] looking at location <X> <Y> <Z> [radius <r>]",
      "looked block|parent_block|entity|player|npc|location|distance|type|name|kind|id|facing|hp|max_hp [of <player>]"
    ],
    desc: {
      ru: "Умные события наведения прицела для **блоков** (включая ячейки автохитбокса `geo_collider`), **игроков**, **сущностей/мобов**, **NPC** и **конкретных точек мира** (`location X Y Z radius r`).\n• **Нулевая нагрузка на сервер:** клиент сам делает лёгкий ~10 Гц raycast (только если на сервере есть хотя бы один обработчик `on look at/away` или `Look-HUD`) и отправляет крошечный пакет **ТОЛЬКО в момент смены цели** с антидребезгом 60 мс (0 пакетов, пока игрок смотрит на один объект).\n• **Данные в событии `on look at` (расширено в v1.5.5):** доступны объекты `event-block`, `event-entity`, `event-location`, цель **`target`** во ВСЕХ выражениях (`prefix of target`, `suffix of target`, `group of target`, `meta \"key\" of target`, `health of target`, `target's health`, `target's gamemode`, `attribute \"...\" of target` и др., а также синонимы `target-player`, `target-entity`, `looked-player`, `looked-entity`) и полный набор плейсхолдеров: `%target%`, `%target_name%`, `%target_id%`, `%target_kind%` (`block`/`player`/`entity`/`npc`/`location`), `%target_type%`, `%target_uuid%`, `%target_npc%`, `%target_hp%`, `%target_max_hp%`, `%target_prefix%`, `%target_suffix%`, `%target_group%`, `%target_groups%`, `%target_display_name%`, `%target_gamemode%`, `%target_ping%`, `%target_food%`, `%target_armor%`, `%target_level%`, `%target_xp%`, `%target_tool%`, `%target_offhand%`, `%target_helmet%`, `%target_chestplate%`, `%target_leggings%`, `%target_boots%`, `%target_world%`, `%target_biome%`, `%target_sneaking%`, `%target_sprinting%`, `%target_flying%`, `%target_block%`, `%parent_block%`, `%facing%`, `%location%`, `%x%`, `%y%`, `%z%`, `%distance%`.\n• **Данные в `on look away`:** дополнительно доступны `%old_target%`, `%old_target_name%`, `%old_target_kind%`, `%old_target_id%`, `%old_target_block%`, `%old_parent_block%`, `%old_target_distance%`.\n• **Условия и выражения в любом месте скрипта:** `<player> is [not] looking at ...` и `looked <block|parent_block|entity|player|npc|location|distance|type|name|kind|id|facing|hp|max_hp> [of <player>]` читают актуальную валидированную цель игрока без повторного рейкаста.",
      en: "Smart crosshair aim events for **blocks** (including `geo_collider` auto-hitbox cells), **players**, **entities/mobs**, **NPCs**, and **exact world hotspots** (`location X Y Z radius r`).\n• **Zero server overhead:** the client runs a lightweight ~10 Hz raycast (only when at least one `on look at/away` handler or Look-HUD exists) and sends a tiny packet **ONLY when the targeted object changes** with 60ms debounce (0 packets while looking at the same target).\n• **Data inside `on look at` (expanded in v1.5.5):** provides `event-block`, `event-entity`, `event-location`, the **`target`** selector across ALL expressions (`prefix of target`, `suffix of target`, `group of target`, `meta \"key\" of target`, `health of target`, `target's health`, `target's gamemode`, `attribute \"...\" of target`, plus aliases `target-player`, `target-entity`, `looked-player`, `looked-entity`), and rich placeholders: `%target%`, `%target_name%`, `%target_id%`, `%target_kind%` (`block`/`player`/`entity`/`npc`/`location`), `%target_type%`, `%target_uuid%`, `%target_npc%`, `%target_hp%`, `%target_max_hp%`, `%target_prefix%`, `%target_suffix%`, `%target_group%`, `%target_groups%`, `%target_display_name%`, `%target_gamemode%`, `%target_ping%`, `%target_food%`, `%target_armor%`, `%target_level%`, `%target_xp%`, `%target_tool%`, `%target_offhand%`, `%target_helmet%`, `%target_chestplate%`, `%target_leggings%`, `%target_boots%`, `%target_world%`, `%target_biome%`, `%target_sneaking%`, `%target_sprinting%`, `%target_flying%`, `%target_block%`, `%parent_block%`, `%facing%`, `%location%`, `%x%`, `%y%`, `%z%`, `%distance%`.\n• **Data inside `on look away`:** also provides `%old_target%`, `%old_target_name%`, `%old_target_kind%`, `%old_target_id%`, `%old_target_block%`, `%old_parent_block%`, `%old_target_distance%`.\n• **Conditions & expressions anywhere:** `<player> is [not] looking at ...` and `looked <block|parent_block|entity|player|npc|location|distance|type|name|kind|id|facing|hp|max_hp> [of <player>]` read the player's latest validated target without redundant raycasts."
    },
    example: {
      ru: `# Реакция на взгляд на другого игрока: префикс, суффикс, группа, переменные и выражения of target (v1.5.5)
on look at player range 8:
	send action bar "&f%prefix of target%&b%target_name%&f%suffix of target% &8| &e%group of target% &8| &a%health of target% HP &7(%distance%м)" to player

# Реакция на взгляд на кастомную дверь (или её geo_collider!) и отведение взгляда
on look at block "*scp_door*" range 5:
	send action bar "&7Дверь: &f%parent_block% &8(%facing%)" to player

on look away from block "*scp_door*":
	send action bar "" to player

# Реакция на взгляд на секретную точку в мире (X Y Z radius r) и проверка в команде
on look at location 12.5 65.0 -8.5 radius 1.8 range 12:
	send "&dВы заметили скрытый символ в точке %x%, %y%, %z%!" to player

command /whatilook:
	if player is looking at npc:
		reply "&eВы смотрите на NPC: &f%looked npc of player% &7(%looked distance of player%м)"
	else:
		reply "&7Цель (%looked kind of player%): &f%looked name of player% &8[%looked id of player%]"`,
      en: `# React when looking at another player: prefix, suffix, group, variables, and target expressions (v1.5.5)
on look at player range 8:
	send action bar "&f%prefix of target%&b%target_name%&f%suffix of target% &8| &e%group of target% &8| &a%health of target% HP &7(%distance%m)" to player

# React when looking at a custom door (including its geo_collider cells) and looking away
on look at block "*scp_door*" range 5:
	send action bar "&7Door: &f%parent_block% &8(%facing%)" to player

on look away from block "*scp_door*":
	send action bar "" to player

# React when looking at a world hotspot (X Y Z radius r) and query in commands
on look at location 12.5 65.0 -8.5 radius 1.8 range 12:
	send "&dYou spotted a hidden mark at %x%, %y%, %z%!" to player

command /whatilook:
	if player is looking at npc:
		reply "&eLooking at NPC: &f%looked npc of player% &7(%looked distance of player%m)"
	else:
		reply "&7Target (%looked kind of player%): &f%looked name of player% &8[%looked id of player%]"`
    },
    since: "1.5.4", related: ["hud-look-inspect", "event-turning-around", "event-move", "expr-geo-collider-parent"]
  },
  {
    id: "event-move", category: "events",
    name: { ru: "Движение игрока (on move)", en: "Player move (on move)" },
    syntax: ["on move:"],
    desc: {
      ru: "Срабатывает в каждом тике, когда изменились координаты игрока (`x`, `y`, `z`). Можно отменить (`cancel event`) — игрок вернётся на прежнюю позицию с обнулением скорости. Плейсхолдеры: `%x%`, `%y%`, `%z%`, `%from_x%`, `%from_y%`, `%from_z%`, `%yaw%`, `%pitch%`, `%distance%`, `%moved%`, `%turned%`.\nПредсказуемый запрет блокирует ввод на клиенте. При заблокированной попытке координаты не меняются, `%distance%` равно 0.",
      en: "Fires each tick when the player's position (`x`, `y`, `z`) changes. Cancelable (`cancel event` reverts position and clears velocity). Placeholders: `%x%`, `%y%`, `%z%`, `%from_x%`, `%from_y%`, `%from_z%`, `%yaw%`, `%pitch%`, `%distance%`, `%moved%`, `%turned%`.\nPredictable restrictions suppress client input. A blocked attempt reports unchanged coordinates and `%distance%` of 0."
    },
    example: `# Заморозка игрока на месте (можно осматриваться, но нельзя ходить)
on move:
	if {-frozen::%player%} is true:
		cancel event
		send action bar "&bВы заморожены!" to player`,
    since: "0.8.8", related: ["eff-cancel","event-turning-around", "event-move-or-turning-around", "event-jump"]
  },
  {
    id: "event-turning-around", category: "events",
    name: { ru: "Поворот камеры (on turning around)", en: "Turning around (on turning around)" },
    syntax: ["on turning around:", "on turn around:", "on turn:", "on look:"],
    desc: {
      ru: "Срабатывает, когда игрок повернул голову/камеру (`yaw` или `pitch`). Можно отменить (`cancel event`) — углы обзора вернутся к прежним. Плейсхолдеры: `%yaw%`, `%pitch%`, `%from_yaw%`, `%from_pitch%`, `%x%`, `%y%`, `%z%`, `%moved%`, `%turned%`.\nПредсказуемый запрет блокирует ввод на клиенте. При заблокированной попытке координаты не меняются, `%distance%` равно 0.",
      en: "Fires when the player rotates their camera (`yaw` or `pitch`). Cancelable (`cancel event` restores previous rotation). Placeholders: `%yaw%`, `%pitch%`, `%from_yaw%`, `%from_pitch%`, `%x%`, `%y%`, `%z%`, `%moved%`, `%turned%`.\nPredictable restrictions suppress client input. A blocked attempt reports unchanged coordinates and `%distance%` of 0."
    },
    example: `# Блокировка поворота камеры во время кат-сцены
on turning around:
	if {-cutscene::%player%} is true:
		cancel event`,
    since: "0.8.8", related: ["eff-cancel","event-move", "event-move-or-turning-around"]
  },
  {
    id: "event-move-or-turning-around", category: "events",
    name: { ru: "Движение или поворот (on move or turning around)", en: "Move or turning around" },
    syntax: ["on move or turning around:"],
    desc: {
      ru: "Срабатывает **один раз за тик**, если игрок сдвинулся с места и/или повернул камеру. Можно отменить (`cancel event` откатывает то, что изменилось — позицию, поворот или оба). Удобно для полной заморозки, отмены телепортации при движении или снятия AFK. Плейсхолдеры: `%moved%`, `%turned%`, `%distance%`, `%x%`, `%y%`, `%z%`, `%yaw%`, `%pitch%`.\nПредсказуемый запрет блокирует ввод на клиенте. При заблокированной попытке координаты не меняются, `%distance%` равно 0.",
      en: "Fires **once per tick** when the player moves and/or rotates the camera. Cancelable (`cancel event` reverts whichever changed). Great for full freeze, cancelling teleport warmup, or clearing AFK. Placeholders: `%moved%`, `%turned%`, `%distance%`, `%x%`, `%y%`, `%z%`, `%yaw%`, `%pitch%`.\nPredictable restrictions suppress client input. A blocked attempt reports unchanged coordinates and `%distance%` of 0."
    },
    example: `# Отмена телепортации на спавн, если игрок шевельнулся или повернулся
on move or turning around:
	if {-tp-wait::%player%} is true:
		delete {-tp-wait::%player%}
		send "&cТелепортация отменена — вы пошевелились!" to player

# Полный стан (нельзя ни ходить, ни крутить камерой)
on move or turning around:
	if {-stunned::%player%} is true:
		cancel event`,
    since: "0.8.8", related: ["eff-cancel","event-move", "event-turning-around"]
  },
  {
    id: "event-command", category: "events",
    name: { ru: "Перехват команды", en: "Command event" },
    syntax: ["on command:"],
    desc: {
      ru: "Срабатывает перед выполнением любой команды игроком. Можно отменить (`cancel event`). Плейсхолдеры: `%command%`, `%args%`.",
      en: "Fires before any player command runs. Cancelable. Placeholders: `%command%`, `%args%`."
    },
    example: `# Скрытие служебных команд от обычных игроков
on command:
	if %command% is "plugins" or "pl" or "ver":
		if player is not op:
			cancel event
			send "&cНеизвестная команда." to player

# Логирование всех команд администраторов
on command:
	if player is op:
		log "[CMD] %player%: /%command% %args%"`,
    since: "0.5.3", related: []
  },
  {
    id: "event-item-break", category: "events",
    name: { ru: "Поломка инструмента", en: "Item break" },
    syntax: ["on item break:"],
    desc: {
      ru: "Срабатывает, когда ломается инструмент или броня игрока. Плейсхолдер: `%item%`.\nОтмена при износе сохраняет 1 единицу прочности.",
      en: "Fires when a player's tool or armor breaks. Placeholder: `%item%`.\nCancelling a durability break keeps one durability point."
    },
    example: `# Предупреждение и звук при поломке инструмента
on item break:
	play sound entity.item.break to player with volume 1 pitch 0.8
	send "&cВаш предмет &f%item% &cсломался!" to player`,
    since: "0.5.3", related: ["eff-cancel",]
  },
  {
    id: "expr-clicked", category: "expressions",
    name: { ru: "Кликнутая сущность / игрок / блок", en: "Clicked entity / player / block" },
    syntax: [
      "clicked entity",
      "clicked player",
      "clicked block"
    ],
    desc: {
      ru: "Внутри `on right click:` возвращает id сущности, ник игрока или id блока, по которому кликнули. Если клик был не по сущности/игроку — значение не задано (`is not set`).",
      en: "Inside `on right click:`, returns the clicked entity id, player name, or block id. Unset if not applicable."
    },
    example: `on right click:
	if clicked player is set:
		send "&eВы кликнули по игроку: %clicked_player%" to player
	else if clicked entity is set:
		send "&7Клик по сущности: %clicked_entity%" to player
	else if clicked block is set:
		send "&7Клик по блоку: %block%" to player`,
    since: "0.5.3", related: []
  },
  {
    id: "expr-math", category: "expressions",
    name: { ru: "Математика и случайный элемент", en: "Math & random element" },
    syntax: [
      "<a> + <b>",
      "<a> - <b>",
      "<a> * <b>",
      "<a> / <b>",
      "<a> % <b>",
      "<a> ^ <b>",
      "round(<x>)",
      "round up(<x>)",
      "round down(<x>)",
      "floor(<x>)",
      "ceil(<x>)",
      "abs(<x>)",
      "sqrt(<x>)",
      "min(<a>, <b>)",
      "max(<a>, <b>)",
      "clamp(<v>, <lo>, <hi>)",
      "random element out of {list::*}"
    ],
    desc: {
      ru: "Точная десятичная арифметика с приоритетом операций (`+`, `-`, `*`, `/`, `%` остаток, `^` степень) и скобками `( ... )`. Встроенные функции: `round(x)` (округлить), `round up(x)` / `ceil(x)` (вверх), `round down(x)` / `floor(x)` (вниз), `abs(x)` (модуль), `sqrt(x)` (корень), `min(a, b)`, `max(a, b)`, `clamp(v, lo, hi)` (ограничить в диапазоне). Также выбор случайного значения из списка: `random element out of {list::*}`.",
      en: "Exact decimal arithmetic with operator precedence (`+`, `-`, `*`, `/`, `%`, `^`) and parentheses `( ... )`. Built-in functions: `round(x)`, `round up(x)` / `ceil(x)`, `round down(x)` / `floor(x)`, `abs(x)`, `sqrt(x)`, `min(a, b)`, `max(a, b)`, `clamp(v, lo, hi)`. Plus `random element out of {list::*}`."
    },
    example: `# Формулы с приоритетом и функциями
set {-dmg} to round((health of player + 4) * 1.5)
set {-clamped} to clamp({-dmg}, 1, 20)
set {-dist} to sqrt(3 ^ 2 + 4 ^ 2)

# Случайная награда из списка
set {-prize} to random element out of {rewards::*}
give player {-prize} 1`,
    since: "0.5.3", related: []
  },
  {
    id: "struct-loop-while", category: "structures",
    name: { ru: "Циклы loop N times и while", en: "loop N times & while loops" },
    syntax: [
      "loop <number> times:",
      "while <condition>:"
    ],
    desc: {
      ru: "`loop N times:` повторяет блок N раз (текущий шаг в `%loop-number%`). `while <условие>:` выполняется, пока условие истинно (ограничено бюджетом шагов).",
      en: "`loop N times:` repeats N times (`%loop-number%`). `while <condition>:` repeats while true (bounded by step budget)."
    },
    example: `# Повторить действие N раз (индекс в %loop-number%)
command /countdown:
	loop 5 times:
		send "&eШаг #%loop-number%" to player

# Цикл while с условием (ограничен maxScriptSteps)
command /fill_list:
	set {-i} to 1
	while {-i} <= 5:
		add "Пункт %{-i}%" to {-items::*}
		add 1 to {-i}`,
    since: "0.5.3", related: []
  },
  {
    id: "eff-particle", category: "effects",
    name: { ru: "Частицы (обычные, цветные и кольца)", en: "Particles (standard, colored & rings)" },
    syntax: [
      "spawn [colored] particle <id|#HEX> [at <target|location|x y z>] [count <N>] [speed <S>] [offset <dx> <dy> <dz>] [color <#HEX|var>] [to_color <#HEX>] [scale <S>] [for <listeners>]",
      "spawn particle ring|circle <id|#HEX> [at <target|location|x y z>] radius <R> [points <N>] [color <#HEX>] [to_color <#HEX>] [scale <S>] [for <listeners>]"
    ],
    desc: {
      ru: "Единый синтаксис спавна обычных, цветных, двухцветных градиентных и кольцевых частиц! По умолчанию `count 12`, `speed 0.05`. Популярные id: `flame`, `heart`, `crit`, `enchanted_hit`, `smoke`, `large_smoke`, `portal`, `enchant`, `soul_fire_flame`, `explosion`, `cloud`, `happy_villager`, `angry_villager`, `end_rod`, `snowflake`, `cherry_leaves`, `totem_of_undying`, `note`, `dust`, `sonic_boom`. Любой цвет (`#RRGGBB`, `#RGB`, `0xHEX`, `rgb(r,g,b)`, имя `red`/`cyan` или переменная `{c}`) через `color` (или сразу вместо `<id>`) автоматически создаёт цветные частицы, а `to_color` добавляет плавный переход цвета. Если в `<id>` указан кастомный эффект из `define particle`, он также автоматически воспроизводится со всеми параметрами (`at {loc}`, `count`, `radius`, `color`, `to_color`, `scale`, `speed`); для полного управления режимами (`once`/`loop`), целью полёта `to` и `stop vfx` используйте `play vfx` / `spawn vfx`.",
      en: "Unified syntax for spawning standard, hex-colored, two-color gradient, and ring particles! Defaults: `count 12`, `speed 0.05`. Popular ids: `flame`, `heart`, `crit`, `enchanted_hit`, `smoke`, `large_smoke`, `portal`, `enchant`, `soul_fire_flame`, `explosion`, `cloud`, `happy_villager`, `angry_villager`, `end_rod`, `snowflake`, `cherry_leaves`, `totem_of_undying`, `note`, `dust`, `sonic_boom`. Passing any color (`#RRGGBB`, `#RGB`, `0xHEX`, `rgb(r,g,b)`, named `red`/`cyan`, or a `{c}` variable) via `color` (or directly as `<id>`) automatically spawns colored dust particles, and `to_color` enables smooth two-color transitions. Passing a custom `define particle` ID also automatically plays that VFX with all overrides (`at {loc}`, `count`, `radius`, `color`, `to_color`, `scale`, `speed`); for full animation-style modes (`once`/`loop`), `to` destination flight, and `stop vfx`, use `play vfx` / `spawn vfx`."
    },
    example: {
      ru: `# 1. Обычные ванильные частицы
spawn particle flame at player count 25 speed 0.08
spawn particle heart at location of targeted block count 10
spawn particle totem_of_undying at player ~~vector(0, 1, 0) count 40 speed 0.25

# 2. Цветные и градиентные частицы (тот же синтаксис!)
spawn particle color #00FFCC at player count 30 scale 1.4
spawn particle #FF44AA at location of targeted block count 20 to_color #38BDF8
spawn particle dust at player count 25 offset 0.5 1.0 0.5 color red for player

# 3. Кольцо частиц (обычное или цветное)
spawn particle ring dust at player radius 2.5 points 36 color #FF44AA to_color #7C3AED`,
      en: `# 1. Standard vanilla particles
spawn particle flame at player count 25 speed 0.08
spawn particle heart at location of targeted block count 10
spawn particle totem_of_undying at player ~~vector(0, 1, 0) count 40 speed 0.25

# 2. Colored & gradient particles (same unified syntax!)
spawn particle color #00FFCC at player count 30 scale 1.4
spawn particle #FF44AA at location of targeted block count 20 to_color #38BDF8
spawn particle dust at player count 25 offset 0.5 1.0 0.5 color red for player

# 3. Particle ring (standard or colored)
spawn particle ring dust at player radius 2.5 points 36 color #FF44AA to_color #7C3AED`
    },
    since: "0.5.3", related: ["struct-define-particle", "eff-sound", "eff-camera"]
  },
  {
    id: "eff-scoreboard", category: "effects",
    name: { ru: "Скорборд (боковая панель)", en: "Scoreboard sidebar" },
    syntax: [
      "set scoreboard title \"...\" [for <target>]",
      "set scoreboard line <N> to \"...\" [for <target>]",
      "clear scoreboard [of <target>]"
    ],
    desc: {
      ru: "Персональный сайдбар-скорборд для каждого игрока с поддержкой цветов `&` и плейсхолдеров.",
      en: "Per-player sidebar scoreboard with `&` colors and placeholders."
    },
    example: `# Персональная боковая панель при входе
on join or load:
	set scoreboard title "&6&lMyServer" for player
	set scoreboard line 4 to "&7" for player
	set scoreboard line 3 to "&7Игрок: &f%player%" for player
	set scoreboard line 2 to "&7Монеты: &e%{coins::%player%}%" for player
	set scoreboard line 1 to "&7Онлайн: &a%online%" for player

# Убрать скорборд
command /hidesb:
	clear scoreboard of player`,
    since: "0.5.3", related: []
  },
  {
    id: "eff-push", category: "effects",
    name: { ru: "Толчок сущности/игрока (push)", en: "Push entity / player" },
    syntax: [
      "push <target-entity> away from|from|towards|in direction of <source> [with force <N>]",
      "push <target-entity> upwards|downwards|forwards|backwards|north|south|east|west [with force <N>]"
    ],
    desc: {
      ru: "Добавляет импульс игроку или любой сущности (`player`, `targeted player`, `targeted entity`, `entities in radius N of player`, `@e[...]`). Поддерживает два режима:\n• **Относительно источника** (игрока, другой сущности или локации): `away from` / `from` (оттолкнуть от источника), `towards` (притянуть к источнику), `in direction of` (толкнуть по направлению взгляда источника).\n• **По направлению**: `upwards` (`up`), `downwards` (`down`), `forwards` (`forward`), `backwards` (`backward`), `north`, `south`, `east`, `west`.\nСила задаётся через `with force <N>` (или `with speed <N>`, `with <N>`).",
      en: "Adds a velocity impulse to a player or any entity (`player`, `targeted player`, `targeted entity`, `entities in radius N of player`, `@e[...]`). Supports two modes:\n• **Relative to a source** (player, entity, or location): `away from` / `from` (knock back from source), `towards` (pull toward source), `in direction of` (push along source's look vector).\n• **Directional**: `upwards` (`up`), `downwards` (`down`), `forwards` (`forward`), `backwards` (`backward`), `north`, `south`, `east`, `west`.\nStrength via `with force <N>` (or `with speed <N>`, `with <N>`)."
    },
    example: `# Оттолкнуть цель в прицеле (моба или игрока) от игрока
push targeted entity away from player with force 1.5
push targeted player from player with force 2

# Оттолкнуть игрока от сущности или всех мобов вокруг себя
push player away from targeted entity with force 1.2
push entities in radius 5 of player away from player with force 1.5

# Притянуть к себе или толкнуть по взгляду игрока
push targeted entity towards player with force 1.2
push targeted entity in direction of player with force 2

# Классические направления
push player upwards with force 1.2
push targeted entity upwards with force 1.4`,
    since: "0.8.8", related: ["event-jump", "event-move"]
  },
  {
    id: "eff-spawn-entity", category: "effects",
    name: { ru: "Спавн сущности (с NBT и экипировкой)", en: "Spawn entity (NBT & gear)" },
    syntax: ["spawn entity \"<id>\" at <target|location|x y z> [named \"...\"] [with health <N>] [with nbt \"{...}\"] [with weapon|helmet|chestplate|leggings|boots <item>]"],
    desc: {
      ru: "Спавнит любую ванильную или модовую сущность (`minecraft:zombie`, `minecraft:skeleton`, `minecraft:villager`, `minecraft:iron_golem`, `minecraft:wolf`, `minecraft:armor_stand` и т.д.). Опции: `named \"...\"` (имя с цветами `&`), `with health <N>` (максимальное и текущее здоровье), `with nbt \"{...}\"` (любые SNBT-теги), экипировка: `with weapon <предмет>`, `with helmet <предмет>`, `with chestplate <предмет>`, `with leggings <предмет>`, `with boots <предмет>`.",
      en: "Spawns any vanilla or modded entity (`minecraft:zombie`, `minecraft:skeleton`, `minecraft:villager`, `minecraft:iron_golem`, `minecraft:wolf`, `minecraft:armor_stand`, etc.). Options: `named \"...\"`, `with health <N>`, `with nbt \"{...}\"`, gear: `with weapon`, `with helmet`, `with chestplate`, `with leggings`, `with boots`."
    },
    example: `# Мини-босс в полном снаряжении и со свечением
spawn entity "minecraft:zombie" at player named "&c&lКороль зомби" with health 120 with weapon diamond_sword with helmet golden_helmet with chestplate iron_chestplate with nbt "{Glowing:1b}"

# Неподвижный NPC-торговец в точке прицела
spawn entity "minecraft:villager" at location of targeted block named "&6Торговец" with nbt "{NoAI:1b,Invulnerable:1b}"`,
    since: "0.5.3", related: []
  },
  {
    id: "eff-lightning-fake", category: "effects",
    name: { ru: "Декоративная молния (без урона)", en: "Fake / visual lightning" },
    syntax: ["strike fake|effect|visual lightning at <target|location|x y z>"],
    desc: {
      ru: "Бьёт декоративной молнией без урона и поджога.",
      en: "Strikes visual-only lightning without damage or fire."
    },
    example: `# Визуальная молния без урона и огня (для эффектов и приветствий)
strike fake lightning at player
strike visual lightning at location of targeted block`,
    since: "0.5.3", related: []
  },
  {
    id: "eff-explosion", category: "effects",
    name: { ru: "Взрыв (обычный и безопасный)", en: "Explosion (normal & safe)" },
    syntax: ["create [safe] explosion at <target|location|x y z> [with power <N>]"],
    desc: {
      ru: "Создаёт взрыв. Слово `safe` отключает разрушение блоков.",
      en: "Creates an explosion. `safe` prevents block destruction."
    },
    example: `# Безопасный взрыв (не ломает блоки) и обычный
create safe explosion at location of targeted block with power 2.5
create explosion at player with power 3`,
    since: "0.5.3", related: []
  },
  {
    id: "screen-input", category: "screen",
    name: { ru: "Поле ввода текста (input)", en: "Text input field (input)" },
    syntax: [
      "input [\"<id>\"] [id <id>] at <x> <y> [size <WxH>] [anchor <A>] [input_style default|underline|pill|flat] [focus_color #hex] [autofocus] [value \"...\"] [placeholder \"...\"] [max <N>] [color #hex] [tooltip \"...\"] [run ...]",
      "value of screen element \"<id>\" [of <target>]",
      "set value of screen element \"<id>\" [for <target>] to <expression>"
    ],
    desc: {
      ru: "Интерактивное текстовое поле в `open screen`. Введённый текст синхронизируется на сервер в реальном времени, вызывает событие `on input \"<id>\":` и доступен через выражение `value of screen element \"<id>\"` (или `input \"<id>\"`). Экран при вводе не закрывается.\n• **Стили поля ввода (v1.4.9, Vanilla и NanoVG):** `input_style` (`style` / `shape`): `default` (рамка), `underline` (минималистичное подчёркивание), `pill` (капсульная строка поиска), `flat` (плоский без рамки). Цвет активного фокуса задаётся параметром `focus_color #RRGGBB`.\n• **Автофокус и отправка по Enter (v1.4.9):** флаг `autofocus` сразу ставит курсор в поле при открытии экрана. Нажатие `Enter` (или `Numpad Enter`) прямо во время ввода запускает элемент с `key enter` (например, кнопку отправки) или событие `on key enter:`, а `set value of screen element \"<id>\" to \"\"` гарантированно очищает активное поле.",
      en: "Interactive text box inside `open screen`. Typed text syncs live to the server, triggers `on input \"<id>\":`, and can be read with `value of screen element \"<id>\"` (or `input \"<id>\"`). Typing never closes the screen.\n• **Input styles (v1.4.9, Vanilla & NanoVG):** `input_style` (`style` / `shape`): `default`, `underline`, `pill`, and `flat`. Customize the focused border/accent with `focus_color #RRGGBB`.\n• **Autofocus & Enter submit (v1.4.9):** `autofocus` puts the cursor into the input immediately when the screen opens. Pressing `Enter` (or `Numpad Enter`) while focused triggers any element with `key enter` (such as a Submit button) or `on key enter:`, and `set value of screen element \"<id>\" to \"\"` reliably clears the active box."
    },
    example: `command /promo:
	open screen "Промокод":
		text "&eВведите промокод:" at 0 -30 anchor center
		input "code" at 0 -10 size 150x20 input_style pill focus_color #38BDF8 autofocus design nanovg placeholder "Например: VIP2026" max 24 tooltip "&7Введите код и нажмите Enter или Применить"
		button "&aПрименить" at 0 22 size 110x20 button_style pill color #22C55E design nanovg run ApplyPromo(player) keep open key enter

function ApplyPromo(p: player):
	set {-code} to value of screen element "code" of p
	if {-code} is "VIP2026":
		send "&aПромокод активирован!" to p
		close screen of p
	else:
		send "&cНеверный код: %{-code}%" to p`,
    since: "0.6.8", related: ["screen-slider","screen-toggle","screen-tooltip","event-gui-change"]
  },
  {
    id: "screen-slider", category: "screen",
    name: { ru: "Слайдер / ползунок (slider)", en: "Slider control (slider)" },
    syntax: [
      "slider [\"<label>\"] id <id> at <x> <y> [size <WxH>] [anchor <A>] from <min> to <max> [value <V>] [step <S>] [color #hex] [slider_style default|pill|thin|neon|ticked] [knob_color #hex] [track_color #hex] [no_value] [tooltip \"...\"] [run ...]"
    ],
    desc: {
      ru: "Интерактивный ползунок с шагом `step` и диапазоном `from <min> to <max>`. При перетаскивании отправляет числовое значение на сервер, вызывает `on slider \"<id>\":` (в `%value%` — текущее число) и опциональный `run`.\n• **Стили и настройка ползунка (v1.4.9, Vanilla и NanoVG):** `slider_style` (`style` / `shape`): `default` (карточка), `pill` (капсульная шкала), `thin` (тонкая линия с круглым бегунком), `neon` (свечение линии и бегунка), `ticked` (шкала с делениями). Дополнительно задаются `knob_color #hex`, `track_color #hex` и флаг `no_value` (скрыть число справа от подписи).",
      en: "Interactive range slider with `from <min> to <max>` and `step`. Dragging syncs the numeric value to the server, fires `on slider \"<id>\":` (`%value%`), and runs the optional `run` action.\n• **Slider styles & colors (v1.4.9, Vanilla & NanoVG):** `slider_style` (`style` / `shape`): `default`, `pill`, `thin`, `neon`, and `ticked`. Also supports `knob_color #hex`, `track_color #hex`, and `no_value` to hide the numeric suffix."
    },
    example: `command /settings:
	open screen "Настройки":
		slider "Громкость" id vol at 0 -16 size 160x20 from 0 to 100 value 75 step 5 slider_style neon color #38BDF8 knob_color #FFFFFF track_color #CC0F172A design nanovg tooltip "&7Перетащите ползунок"

on slider "vol":
	set {vol::%player%} to %value%
	send action bar "&bГромкость: %value%%%" to player`,
    since: "0.6.8", related: ["screen-input","screen-toggle","screen-tooltip","event-gui-change"]
  },
  {
    id: "screen-toggle", category: "screen",
    name: { ru: "Тумблер / чекбокс (toggle)", en: "Toggle / checkbox (toggle)" },
    syntax: [
      "toggle|checkbox [\"<label>\"] id <id> at <x> <y> [size <WxH>] [anchor <A>] [value true|false] [checked] [color #hex] [toggle_style switch|checkbox|pill|led] [knob_color #hex] [off_color #hex] [tooltip \"...\"] [run ...]"
    ],
    desc: {
      ru: "Переключатель (тумблер) `true` / `false` на экране. При клике сразу меняет состояние без закрытия экрана, вызывает `on toggle \"<id>\":` (`%value%` = `true` или `false`) и сохраняет состояние в `value of screen element \"<id>\"`.\n• **Стили и плавная анимация (v1.4.9, Vanilla и NanoVG):** `toggle_style` (`style` / `shape`): `switch` (плавно скользящий тумблер), `checkbox` (чекбокс с галочкой), `pill` (капсульная кнопка-чип), `led` (индикаторная лампа со свечением). Цвета настраиваются через `color` (включён), `off_color` (`track_color`, выключен) и `knob_color` (бегунок/галочка).",
      en: "Boolean toggle switch (`true` / `false`) on a custom screen. Clicking toggles immediately without closing, fires `on toggle \"<id>\":` (`%value%`), and updates `value of screen element \"<id>\"`.\n• **Styles & smooth animation (v1.4.9, Vanilla & NanoVG):** `toggle_style` (`style` / `shape`): `switch` (smooth sliding switch), `checkbox`, `pill` (chip button), and `led` (glowing status dot). Customize colors with `color` (ON), `off_color` (`track_color`, OFF), and `knob_color`."
    },
    example: `command /prefs:
	open screen "Параметры":
		toggle "Показывать HUD" id show_hud at 0 -10 size 150x20 value true toggle_style switch color #22C55E off_color #475569 knob_color #FFFFFF design nanovg tooltip "&7Включить или скрыть интерфейс"
		toggle "Тёмная тема" id dark_ui at 0 16 size 150x20 value false toggle_style checkbox color #38BDF8

on toggle "show_hud":
	if %value% is "true":
		show hud "main" to player
	else:
		hide hud "main" from player`,
    since: "0.6.8", related: ["screen-input","screen-slider","screen-tooltip","event-gui-change"]
  },
  {
    id: "screen-tooltip", category: "screen",
    name: { ru: "Тултипы элементов (tooltip)", en: "Element tooltips (tooltip)" },
    syntax: [
      "... tooltip \"Tooltip\\nSecond line\"",
      "... hover \"Tooltip\""
    ],
    desc: {
      ru: "Параметр `tooltip \"...\"` (или `hover \"...\"`) работает у любых элементов экрана (`button`, `text`, `image`, `slot`, `bar`, `list`, `input`, `slider`, `toggle`). Поддерживаются цветовые коды `&` и переносы строк `\\n`.",
      en: "The `tooltip \"...\"` (or `hover \"...\"`) option works on all screen elements (`button`, `text`, `image`, `slot`, `bar`, `list`, `input`, `slider`, `toggle`). Supports `&` color codes and `\\n` line breaks."
    },
    example: `command /shop:
	open screen "Магазин":
		button "&6Купить меч" at 0 -15 size 130x20 run "/buy sword" keep open tooltip "&eАлмазный меч\\n&7Цена: &a500 монет\\n&8Нажмите ЛКМ"
		image "minecraft:textures/item/golden_apple.png" at 0 20 size 24x24 texture 16x16 hover "&6Золотое яблоко\\n&7Восстанавливает здоровье"`,
    since: "0.6.8", related: ["screen-input","screen-slider","screen-toggle"]
  },
  {
    id: "event-gui-change", category: "events",
    name: { ru: "Изменение контрола GUI", en: "GUI control change" },
    syntax: [
      "on gui change [\"<id>\"]:",
      "on input [\"<id>\"]:",
      "on slider [\"<id>\"]:",
      "on toggle [\"<id>\"]:"
    ],
    desc: {
      ru: "Срабатывает, когда игрок вводит текст в `input`, двигает `slider` или переключает `toggle` на кастомном экране. Плейсхолдеры: `%element%` (id контрола), `%value%` (новое значение), `%screen%` (заголовок экрана).\nОтмена возвращает прежнее значение и пропускает привязанное действие.",
      en: "Fires when a player types into an `input`, moves a `slider`, or clicks a `toggle` on a custom screen. Placeholders: `%element%`, `%value%`, `%screen%`.\nCancellation restores the previous value and skips the bound action."
    },
    example: `# Общий обработчик всех контролов GUI
on gui change:
	send "&7[%screen%] &e%element% &7= &f%value%" to player

# Отдельные обработчики по id элемента
on input "search":
	set {-query::%player%} to %value%

on slider "volume":
	set {vol::%player%} to %value%

on toggle "music":
	if %value% is "true":
		play sound mypack:theme to player
	else:
		stop all sounds for player`,
    since: "0.6.8", related: ["eff-cancel","screen-input","screen-slider","screen-toggle"]
  },
  {
    id: "list-operations", category: "effects",
    name: { ru: "Списки и массивы (send, sort, shuffle, element, join)", en: "Lists & arrays (send, sort, shuffle, element, join)" },
    syntax: [
      "send {list::*} to player   (prints elements separated by commas)",
      "add <value> to {list::*}",
      "remove [all] <value> from {list::*}",
      "remove index <key> from {list::*}",
      "sort {list::*} [ascending|descending]   |   reverse {list::*}   |   shuffle {list::*}",
      "clear {list::*}",
      "element <N> of {list::*}   |   first|last|random element of {list::*}",
      "size|count|amount|length of {list::*}   |   keys|indexes of {list::*}",
      "index of <value> in {list::*}   |   join {list::*} with \", \""
    ],
    desc: {
      ru: "Полный набор операций со списками и словарями `{list::*}` (обновлено в **v1.3.3**): `send {list::*}` выводит перечень элементов через запятую (а не число!), `remove all <знач> from {list::*}` удаляет все совпадения, `shuffle {list::*}` перемешивает, `element <N> of {list::*}` берёт N-й элемент (с 1) или значение по ключу, `keys of {list::*}` возвращает список ключей, плюс `sort`, `reverse`, `clear`, `size of`, `first`/`last`/`random element`, `index of` и `join ... with`.",
      en: "Complete list & map operations on `{list::*}` (upgraded in **v1.3.3**): `send {list::*}` prints comma-separated elements (not a count!), `remove all <val> from {list::*}` deletes every match, `shuffle {list::*}` randomizes order, `element <N> of {list::*}` gets the 1-based Nth item (or key), `keys of {list::*}` returns all keys, plus `sort`, `reverse`, `clear`, `size of`, `first`/`last`/`random element`, `index of`, and `join ... with`."
    },
    example: {
      ru: `# Перечень элементов, перемешивание, доступ по номеру и удаление всех совпадений
command /teamlist:
	clear {team::*}
	add "Steve" to {team::*}
	add "Alex" to {team::*}
	add "Notch" to {team::*}
	send "&aКоманда (%size of {team::*}%): &f%{team::*}%" to sender
	shuffle {team::*}
	send "&eКапитан: &f%element 1 of {team::*}%" to sender
	remove all "Notch" from {team::*}
	send "&7После удаления: &f%{team::*}%" to sender`,
      en: `# Print elements, shuffle, index access, and remove all occurrences
command /teamlist:
	clear {team::*}
	add "Steve" to {team::*}
	add "Alex" to {team::*}
	add "Notch" to {team::*}
	send "&aTeam (%size of {team::*}%): &f%{team::*}%" to sender
	shuffle {team::*}
	send "&eCaptain: &f%element 1 of {team::*}%" to sender
	remove all "Notch" from {team::*}
	send "&7After removal: &f%{team::*}%" to sender`
    },
    since: "0.6.8", related: ["list-conditions","loop-sorted","expr-variable"]
  },
  {
    id: "list-conditions", category: "conditions",
    name: { ru: "Проверки списков (contains, is in, has key, is empty)", en: "List conditions (contains, is in, has key, is empty)" },
    syntax: [
      "{list::*} contains <value>",
      "{list::*} does not contain <value>   |   {list::*} doesn't contain <value>",
      "<value> is [not] in {list::*}   |   <value> isn't in {list::*}",
      "{list::*} has [not] key <key>   |   {list::*} doesn't have key <key>",
      "{list::*} is [not] empty   |   {list::*} is [not] set"
    ],
    desc: {
      ru: "Условия для списков `{list::*}` (расширено в **v1.3.3**): проверка наличия любого значения или аргумента команды (`if {whitelist::*} contains arg-1:` / `if {whitelist::*} doesn't contain arg-1:`), обратная форма (`if arg-1 is in {whitelist::*}:` / `if player is not in {banned::*}:`), проверка ключа (`has key` / `doesn't have key`) и пустоты (`is empty` / `is not set`). Поддерживаются и полные, и сокращённые формы!",
      en: "Conditions for `{list::*}` lists (expanded in **v1.3.3**): check membership with any value or command argument (`if {whitelist::*} contains arg-1:` / `if {whitelist::*} doesn't contain arg-1:`), reverse membership (`if arg-1 is in {whitelist::*}:` / `if player is not in {banned::*}:`), key checks (`has key` / `doesn't have key`), and emptiness (`is empty` / `is not set`). Both full and contracted forms work!"
    },
    example: {
      ru: `# Вайтлист с проверкой arg-1 через contains, doesn't contain и is in
command /wl <text> [text]:
	executable by: players and console
	if arg-1 is "add":
		if arg-2 is not set:
			send "&cУкажите ник: /wl add <ник>" to sender
			stop
		if {wl::*} contains arg-2:
			send "&e%arg-2% уже в списке: &f%{wl::*}%" to sender
		else:
			add arg-2 to {wl::*}
			send "&aДобавлен %arg-2%! Список: &f%{wl::*}%" to sender
	if arg-1 is "check":
		if arg-2 is in {wl::*}:
			send "&a%arg-2% есть в вайтлисте!" to sender
		else:
			send "&c%arg-2% нет в вайтлисте!" to sender`,
      en: `# Whitelist command using contains, doesn't contain, is in, and sender
command /wl <text> [text]:
	executable by: players and console
	if arg-1 is "add":
		if arg-2 is not set:
			send "&cUsage: /wl add <name>" to sender
			stop
		if {wl::*} contains arg-2:
			send "&e%arg-2% is already listed: &f%{wl::*}%" to sender
		else:
			add arg-2 to {wl::*}
			send "&aAdded %arg-2%! List: &f%{wl::*}%" to sender
	if arg-1 is "check":
		if arg-2 is in {wl::*}:
			send "&a%arg-2% is whitelisted!" to sender
		else:
			send "&c%arg-2% is not whitelisted!" to sender`
    },
    since: "0.6.8", related: ["list-operations","loop-sorted","cond-shorthands"]
  },
  {
    id: "cond-text-match", category: "conditions",
    name: { ru: "Проверки текста (contains, starts with, ends with)", en: "Text conditions (contains, starts with, ends with)" },
    syntax: [
      "<text> contains <substring>",
      "<text> does not contain <substring>",
      "<text> starts with <prefix>",
      "<text> does not start with <prefix>",
      "<text> ends with <suffix>",
      "<text> does not end with <suffix>",
      "<text> is [not] empty",
      "length of <text>"
    ],
    desc: {
      ru: "Проверка любого текста, переменной `{var}` или сообщения чата (`message` / `%message%`): содержит ли подстроку (`contains`), начинается ли с символа/префикса (`starts with`), заканчивается ли на суффикс (`ends with`), пуст ли текст (`is empty`), а также длина строки `length of <текст>`.",
      en: "Checks any text, `{var}`, or chat `message` (`%message%`): substring check (`contains`), prefix check (`starts with`), suffix check (`ends with`), emptiness (`is empty`), plus `length of <text>`."
    },
    example: `# Префикс чата и фильтр слов
on chat:
	if message starts with "!":
		cancel event
		broadcast "&6[Глобал] &f%player%: &e%message%"
	else if message contains "спам" or "чит":
		cancel event
		send "&cЗапрещённое слово!" to player

# Проверка суффикса, пустоты и длины строки
command /nick <text>:
	if arg-1 is empty:
		send "&cНик пустой!" to player
		stop
	set {-len} to length of arg-1
	if {-len} > 16:
		send "&cСлишком длинный ник (%{-len}% > 16)" to player
	else if arg-1 ends with "_bot":
		send "&cНедопустимый суффикс!" to player`,
    since: "0.7.0", related: ["list-conditions"]
  },
  {
    id: "loop-sorted", category: "structures",
    name: { ru: "Цикл по ключам и сортированный цикл", en: "Key/value loop & sorted loop" },
    syntax: [
      "loop {map::*}:",
      "loop {map::*} sorted [ascending|descending]:"
    ],
    desc: {
      ru: "Перебирает все прямые пары ключ/значение `{map::*}`. Внутри доступны `loop-index` (`%loop-index%`) и `loop-value` (`%loop-value%`). С модификатором `sorted descending` (или `ascending`) перебирает элементы по возрастанию/убыванию значений без изменения исходной таблицы — идеально для Топ-10.",
      en: "Iterates all direct key/value entries of `{map::*}` with `loop-index` (`%loop-index%`) and `loop-value` (`%loop-value%`). Adding `sorted descending` (or `ascending`) iterates in sorted value order without mutating the map — ideal for Top-10 leaderboards."
    },
    example: `# Топ-10 богатейших игроков по убыванию
command /top:
	set {-rank} to 0
	send "&6=== ТОП-10 ИГРОКОВ ===" to player
	loop {coins::*} sorted descending:
		add 1 to {-rank}
		send "&e#%{-rank}% &f%loop-index% &7— &a%loop-value% монет" to player
		if {-rank} >= 10:
			stop

# Вывод списка по возрастанию
command /cheapest:
	loop {prices::*} sorted ascending:
		send "&f%loop-index%: &e%loop-value%" to player`,
    since: "0.6.8", related: ["list-operations","list-conditions"]
  },
  {
    id: "eff-stop-sound", category: "effects",
    name: { ru: "Остановка звука и кастомные звуки", en: "Stop sound & custom sounds" },
    syntax: [
      "play sound <ns:sound_id> to <target> [with volume <V> [pitch <P>]]",
      "stop sound [<id>] for|to <target>",
      "stop all sounds for|to <target>"
    ],
    desc: {
      ru: "`play sound` поддерживает кастомные `.ogg` звуки из `scriptcraft/resources/assets/<ns>/sounds/` + `sounds.json` (автоматически синхронизируются клиентам). `stop sound` останавливает конкретный звук или все звуки у игрока.",
      en: "`play sound` supports custom `.ogg` sounds from `scriptcraft/resources/assets/<ns>/sounds/` + `sounds.json` (auto-synced to clients). `stop sound` stops a specific sound or all sounds for the target."
    },
    example: `# Включить кастомный саундтрек и остановить его по команде
command /music:
	play sound mypack:boss_theme to player with volume 0.8 pitch 1.0

command /stopmusic:
	stop sound mypack:boss_theme for player

command /muteall:
	stop all sounds for player`,
    since: "0.6.8", related: ["eff-sound"]
  },
  {
    id: "eff-camera", category: "effects",
    name: { ru: "Эффекты камеры (shake, fade, fov, roll)", en: "Camera effects (shake, fade, fov, roll)" },
    syntax: [
      "shake camera of <target> [with intensity <N>] [for <T> ticks|seconds]",
      "fade screen of <target> [to #RRGGBB] [in <T> stay <T> out <T> [ticks]]",
      "fade screen of <target> [to #RRGGBB] for <N> seconds",
      "set camera fov of <target> to <offset> [for <T> ticks|seconds]",
      "roll|tilt camera of <target> by <degrees> [for <T> ticks|seconds]",
      "reset camera of <target>"
    ],
    desc: {
      ru: "Плавные клиентские эффекты камеры: встряска (`shake camera`), затемнение или вспышка экрана (`fade screen`), динамический зум/FOV (`set camera fov`), наклон камеры (`roll camera`) и мгновенный сброс (`reset camera`).",
      en: "Smooth client-side camera effects: camera shake (`shake camera`), screen fade/flash (`fade screen`), dynamic FOV offset (`set camera fov`), camera roll/tilt (`roll camera`), and instant reset (`reset camera`)."
    },
    example: `# Комбо-эффект удара босса: тряска + красная вспышка + зум + наклон
command /impact:
	shake camera of player with intensity 2.5 for 1.5 seconds
	fade screen of player to #FF2200 in 3 stay 4 out 15 ticks
	set camera fov of player to -15 for 20 ticks
	roll camera of player by 8 for 15 ticks

# Плавное затемнение экрана перед телепортом
command /cinematic_tp:
	fade screen of player to #000000 for 2 seconds
	wait 1 second
	teleport player to world spawn

# Мгновенный сброс всех эффектов камеры
command /camreset:
	reset camera of player`,
    since: "0.6.8", related: ["eff-particle","eff-sound"]
  },
  {
    id: "cfg-studio-history-profiler", category: "config",
    name: { ru: "История версий и профайлер студии", en: "Script version history & Studio profiler" },
    syntax: [
      "studio.scriptHistoryEnabled = true",
      "studio.scriptHistoryRetentionDays = 3",
      "studio.profilerEnabled = true"
    ],
    desc: {
      ru: "Перед каждым сохранением скрипта в студии создаётся снимок предыдущей версии в `scriptcraft/history/` (кнопка «История» в редакторе позволяет просматривать и откатывать версии). Старые версии автоматически удаляются через `scriptHistoryRetentionDays` дней (по умолчанию `3`, `0` — хранить бессрочно). Профайлер в студии показывает MSPT сервера, затраты каждого скрипта/события/цикла; его можно включать/выключать на сервере, а также полностью скрыть для клиента в настройках студии (шестерёнка).",
      en: "Before every save in Studio, a snapshot of the previous script version is stored in `scriptcraft/history/` (use the History button in the editor to preview & restore). Old versions auto-delete after `scriptHistoryRetentionDays` days (default `3`, `0` = keep forever). The Studio Profiler shows server MSPT and per-script/event/loop timings; it can be toggled on the server and hidden/disabled per-client in Studio Settings."
    },
    example: `[studio]
	liveEdit = true
	requireOp = true
	scriptHistoryEnabled = true
	scriptHistoryRetentionDays = 3
	profilerEnabled = true`,
    since: "0.6.8", related: []
  },
  {
    id: "expr-string-ops", category: "expressions",
    name: { ru: "Строковые функции (replace, split, lowercase, substring)", en: "String functions (replace, split, lowercase, substring)" },
    syntax: [
      "replace <what> with <with> in {<variable>}",
      "replace <what> with <with> in <expression>",
      "split <text> by <delimiter> into {<list>::*}",
      "lowercase [of] <expression>",
      "uppercase [of] <expression>",
      "trim [of] <expression>",
      "substring [of] <expression> from <start> [to <end>]"
    ],
    desc: {
      ru: "Полный набор работы со строками:\n• `replace \"a\" with \"b\" in {-s}` — заменяет все вхождения прямо в переменной (или как выражение в `set {-out} to replace ...`).\n• `split {-s} by \",\" into {-arr::*}` — разбивает текст по разделителю и сохраняет части в список `{-arr::1}`, `{-arr::2}`…\n• `lowercase` / `uppercase` / `trim` — перевод в нижний/верхний регистр и обрезка пробелов.\n• `substring of {-s} from 1 to 5` — вырезает подстроку (нумерация с `1`; без `to` — до конца строки).",
      en: "Complete string manipulation:\n• `replace \"a\" with \"b\" in {-s}` — replaces all occurrences in-place (or as an expression in `set`).\n• `split {-s} by \",\" into {-arr::*}` — splits into `{-arr::1}`, `{-arr::2}`…\n• `lowercase` / `uppercase` / `trim` — case conversion and whitespace trimming.\n• `substring of {-s} from 1 to 5` — 1-based slice (omit `to` for end of string)."
    },
    example: `# Замена, регистр, обрезка и подстрока
set {-msg} to "  Привет, Мир!  "
set {-clean} to trim of {-msg}
set {-low} to lowercase {-clean}
replace "мир" with "ScriptCraft" in {-low}
set {-part} to substring of {-clean} from 1 to 6

# Разбиение строки в список
split "яблоко,груша,вишня" by "," into {-fruits::*}
loop {-fruits::*}:
\tsend "&e%loop-index%: &f%loop-value%" to player`,
    since: "0.7.6", related: ["cond-text-match", "list-operations"]
  },
  {
    id: "screen-box", category: "screen",
    name: { ru: "Панель / прямоугольник с градиентом (box / rect)", en: "Panel / gradient box (box / rect)" },
    syntax: [
      "box|rect [at <X> <Y>] [size <W>x<H>] [anchor <A>] [color #AARRGGBB] [gradient|to #AARRGGBB] [horizontal|vertical] [border #AARRGGBB] [border_width <N>] [radius <N>] [shadow] [blur] [scale <N>] [rotate <deg>] [hover_scale <N>] [id <id>] [layer <N>] [hidden] [tooltip \"...\"] [run ... | close]"
    ],
    desc: {
      ru: "Рисует современную панель, карточку или разделитель прямо в `open screen` и `create hud` **без PNG-текстур**:\n• `color #AARRGGBB` — основной цвет с прозрачностью (по умолчанию `#CC111827`).\n• `gradient #AARRGGBB` (`to #AARRGGBB`) + `vertical`/`horizontal` — плавный градиент.\n• `border #AARRGGBB` и `border_width <N>` — цвет и толщина рамки.\n• `radius <N>` (0–32) — скруглённые углы у заливки, градиента и рамки.\n• `shadow` — мягкая многослойная тень под панелью.\n• `blur` — эффект матового стекла с тонким верхним бликом.\n• Поддерживает `scale`, `rotate`, `hover_scale`, `id`, `layer`, `hidden`, `tooltip`, `run`, `close` и `animate screen`.",
      en: "Draws a modern rectangle/card in `open screen` or `create hud` **without PNG textures**:\n• `color #AARRGGBB` — fill color with alpha (default `#CC111827`).\n• `gradient #AARRGGBB` (`to #AARRGGBB`) + `vertical`/`horizontal` — smooth gradient.\n• `border #AARRGGBB` and `border_width <N>` — crisp border.\n• `radius <N>` (0–32) — rounded corners for fill, gradient, and border.\n• `shadow` — soft multi-layer drop shadow.\n• `blur` — frosted glass backdrop with subtle top highlight.\n• Supports `scale`, `rotate`, `hover_scale`, `id`, `layer`, `hidden`, `tooltip`, `run`, `close`, and `animate screen`."
    },
    example: `command /card:
\topen screen "Профиль" to player:
\t\t# Скруглённая стеклянная карточка с тенью, blur, градиентом и рамкой
\t\tbox at 0 0 size 240x130 color #CC0F172A gradient #CC1E293B border #FF38BDF8 border_width 1 radius 8 shadow blur layer 0
\t\t# Горизонтальная градиентная полоса-заголовок
\t\trect at 0 -54 size 232x20 color #FF2563EB to #FF7C3AED horizontal radius 5 layer 1
\t\ttext "&f&lПрофиль %player%" at 0 -54 anchor center shadow layer 2`,
    since: "0.7.6", related: ["eff-open-screen", "screen-animate", "screen-transform-sprites", "hud-create"]
  },
  {
    id: "screen-animate", category: "screen",
    name: { ru: "Плавная анимация элемента (animate / tween)", en: "Smooth client animation (animate / tween)" },
    syntax: [
      "animate|tween screen \"<id>\" [for <target>] to <X> <Y> [in <T> ticks|seconds]",
      "animate|tween screen element \"<id>\" [for <target>] to <X> <Y> [in <T> ticks|seconds]"
    ],
    desc: {
      ru: "Плавно перемещает любой элемент открытого экрана (`image`, `box`, `bar`, `text`, `button`, `slot`, `input`, `slider`, `toggle`) в новые координаты `<X> <Y>` прямо на клиенте со скоростью **60+ FPS** в одном компактном дельта-пакете. Длительность задаётся в `ticks` (по умолчанию `6`) или `seconds`. С версии `0.8.3` работает и для полосок `bar` (например, HP-баров над мобами).",
      en: "Smoothly animates any open screen element (`image`, `box`, `bar`, `text`, `button`, `slot`, `input`, `slider`, `toggle`) to `(X, Y)` on the client at **60+ FPS** via a single delta packet. Duration in `ticks` (default `6`) or `seconds`. Since `0.8.3` also supports `bar` elements."
    },
    example: `# Плавный выезд панели и полёт снаряда за 1 пакет
animate screen "menu_panel" for player to 0 0 in 10 ticks
animate screen "projectile_1" for player to 120 -30 in 6 ticks
tween screen "popup" to 0 -60 in 0.5 seconds`,
    since: "0.7.6", related: ["screen-dynamic", "screen-box", "eff-open-screen"]
  },
  {
    id: "eff-hologram", category: "effects",
    name: { ru: "3D-голограммы в мире (TextDisplay)", en: "3D World Holograms (TextDisplay)" },
    syntax: [
      "create hologram \"<id>\" text \"<text>\" at <x y z|location|target> [scale <N>] [billboard center|vertical|horizontal|fixed]",
      "set text of hologram \"<id>\" to \"<text>\"",
      "move hologram \"<id>\" to <x y z|location|target>",
      "remove|delete hologram \"<id>\"",
      "clear holograms"
    ],
    desc: {
      ru: "Создаёт нативные 3D-голограммы Minecraft 1.20.1 (`TextDisplay`) с поддержкой цветов `&`, многострочного текста `\\n`, масштаба `scale` (по умолчанию `1.0`) и режима поворота `billboard`: `center` (всегда к камере, по умолчанию), `vertical`, `horizontal`, `fixed`. Голограммы управляются по строковому `id`.",
      en: "Spawns native Minecraft 1.20.1 `TextDisplay` 3D holograms with `&` colors, `\\n` multiline text, `scale` (default `1.0`), and `billboard` mode (`center`, `vertical`, `horizontal`, `fixed`). Managed by string `id`."
    },
    example: `# Создать 3D-голограмму над игроком
command /holo:
\tcreate hologram "shop" text "&6&lМАГАЗИН\\n&7Нажмите ПКМ по торговцу" at player scale 1.4 billboard center

# Обновить текст, переместить или удалить
set text of hologram "shop" to "&a&lСКИДКА 50%!"
move hologram "shop" to 10 66 -5
remove hologram "shop"`,
    since: "0.7.6", related: ["expr-location", "eff-bossbar"]
  },
  {
    id: "eff-bossbar", category: "effects",
    name: { ru: "Ванильные боссбары сверху экрана (bossbar)", en: "Vanilla BossBars (bossbar)" },
    syntax: [
      "create bossbar \"<id>\" title \"<text>\" [color pink|blue|red|green|yellow|purple|white] [style progress|notched_6|notched_10|notched_12|notched_20] [progress <0..1|0..100>] [for <target>]",
      "set title of bossbar \"<id>\" to \"<text>\"",
      "set progress of bossbar \"<id>\" to <number>",
      "set color of bossbar \"<id>\" to <color>",
      "set style of bossbar \"<id>\" to <style>",
      "show bossbar \"<id>\" to <target>",
      "hide bossbar \"<id>\" from <target>",
      "remove|delete bossbar \"<id>\"",
      "clear bossbars"
    ],
    desc: {
      ru: "Управляет ванильными боссбарами вверху экрана (`ServerBossEvent`).\n• Цвета (`color`): `red`, `blue`, `green`, `yellow`, `pink`, `purple`, `white`.\n• Стили (`style`): `progress` (сплошной), `notched_6`, `notched_10`, `notched_12`, `notched_20` (деления).\n• Прогресс (`progress`): от `0.0` до `1.0` (числа больше `1` автоматически делятся на `100`, например `75` = `0.75`).",
      en: "Controls vanilla top-of-screen BossBars (`ServerBossEvent`).\n• `color`: `red`, `blue`, `green`, `yellow`, `pink`, `purple`, `white`.\n• `style`: `progress`, `notched_6`, `notched_10`, `notched_12`, `notched_20`.\n• `progress`: `0.0`–`1.0` (values > `1` auto-divide by `100`, e.g. `75` → `0.75`)."
    },
    example: `# Показать боссбар события всем игрокам
create bossbar "raid" title "&c&lРЕЙД БОССА" color red style notched_10 progress 1.0 for all players

# Обновить прогресс и заголовок
set progress of bossbar "raid" to 0.45
set title of bossbar "raid" to "&6&lФАЗА 2 — 45%"
set color of bossbar "raid" to yellow

# Скрыть или удалить
hide bossbar "raid" from player
remove bossbar "raid"`,
    since: "0.7.6", related: ["hud-bar", "eff-hologram"]
  },
  {
    id: "eff-item-lore-enchant", category: "effects",
    name: { ru: "Лор, зачарования и макс. здоровье (lore / enchant / max health)", en: "Item Lore, Enchants & Max Health" },
    syntax: [
      "set lore of player's tool to \"<string1\\nstring2>\"",
      "set lore of slot [hotbar] <slot> of <target> to \"<text>\"",
      "add lore \"<string>\" to player's tool | slot [hotbar] <slot> of <target>",
      "clear lore of player's tool | slot [hotbar] <slot> of <target>",
      "enchant player's tool | slot [hotbar] <slot> of <target> with <id> [level <N>]",
      "set max health of <target> to <number>",
      "set player's max health to <number>"
    ],
    desc: {
      ru: "Удобное редактирование предметов и характеристик игрока без сложного SNBT:\n• `set lore` / `add lore` / `clear lore` — задаёт описание (лор) предмета в руке (`player's tool`) или любом слоте (`slot 0`, `slot hotbar 1`, `slot helmet`). Поддерживает цвета `&` (без ванильного курсива) и `\\n` для нескольких строк.\n• `enchant ... with <id> [level <N>]` — накладывает любое ванильное или модовое зачарование (`sharpness`, `unbreaking`, `mending`, `efficiency`, `protection`, `fire_aspect`, `looting`, `fortune`, `silk_touch`, `power`, `infinity`, `frost_walker` и др.) с уровнем `1`–`255`.\n• `set max health of <цель> to <N>` — меняет максимальное здоровье игрока (`Attributes.MAX_HEALTH`, например `40` = 20 сердец).",
      en: "Clean item & attribute editing without raw SNBT:\n• `set lore` / `add lore` / `clear lore` — sets non-italic `&`-colored lore lines (`\\n` separates lines) on `player's tool` or any inventory/hotbar slot.\n• `enchant ... with <id> [level <N>]` — applies any vanilla or modded enchantment (`sharpness`, `unbreaking`, `mending`, `efficiency`, `protection`, etc., level `1`–`255`).\n• `set max health of <target> to <N>` — changes `Attributes.MAX_HEALTH` (`40` = 20 hearts)."
    },
    example: `# Легендарный меч с лором и зачарованиями
command /legend:
\tgive player diamond_sword 1
\tset lore of player's tool to "&6Легендарный клинок\\n&7Урон: &c+15\\n&8Привязан к %player%"
\tadd lore "&a★ Уровень 1" to player's tool
\tenchant player's tool with sharpness level 5
\tenchant player's tool with unbreaking level 3

# Увеличить максимальное здоровье игрока до 20 сердец (40 HP)
set max health of player to 40
heal player`,
    since: "0.7.6", related: ["eff-set-slot", "eff-give-item", "eff-set-health"]
  },
  {
    id: "screen-gui-fx", category: "screen",
    name: { ru: "Всплывающие цифры и GUI-частицы (gui float / gui particle)", en: "Client Floating Numbers & GUI Particles" },
    syntax: [
      "gui float <text> at <X> <Y> [color #RRGGBB] [for <T> ticks] [to|for <target>]",
      "gui particle|particles <preset> [count <N>] at <X> <Y> [color #RRGGBB] [spread <R>] [to|for <target>]"
    ],
    desc: {
      ru: "Создаёт эффекты прямо поверх открытого экрана (`open screen`), полностью анимируемые на клиенте в **60+ FPS** (сервер шлёт всего 1 короткий пакет):\n• `gui float` — всплывающий текст/урон с плавным подъёмом, лёгким pop-эффектом и затуханием.\n• `gui particle` — вспышка 2D-частиц с физикой разлёта, гравитацией и затуханием.\n• Пресеты частиц: `spark` (искры), `explosion` / `boom` (взрыв), `fire` / `flame` (огонь вверх), `ice` / `frost` (снежинки), `poison` (яд), `gold` / `coin` (звёзды золота), `magic` (магия), `heart` / `heal` (сердечки), `smoke` (дым).",
      en: "Spawns 60+ FPS client-side effects over `open screen` using a single tiny packet:\n• `gui float` — rising, pop-scaled, fading floating damage/text.\n• `gui particle` — physics-driven 2D GUI particle burst with gravity and fade.\n• Presets: `spark`, `explosion`/`boom`, `fire`/`flame`, `ice`/`frost`, `poison`, `gold`/`coin`, `magic`, `heart`/`heal`, `smoke`."
    },
    example: `# Всплывающий крит и взрыв искр при попадании в мини-игре
gui float "&c&l-120 CRIT!" at 40 -20 color #FF4444 for 16 ticks to {-team::*}
gui particle "explosion" count 14 at 40 -20 spread 32 to {-team::*}
gui particle "ice" count 10 at -50 10 to player`,
    since: "0.8.3", related: ["screen-animate", "screen-box", "target-varlist"]
  },
  {
    id: "screen-transform-sprites", category: "screen",
    name: { ru: "Поворот, масштаб, hover-scale и спрайтшиты", en: "Rotation, Scale, Hover-Scale & Spritesheets" },
    syntax: [
      "image \"...\" ... [scale <N>] [hover_scale <N>] [rotate <degrees>] [frames <N>] [fps <N>] [follow cursor] [hover_circle <R>] [hover_color #RRGGBB]",
      "text \"...\" ... [scale <N>] [hover_scale <N>] [rotate <degrees>] [follow cursor] [hover_circle <R>] [hover_color #RRGGBB]",
      "set scale of screen [element] \"<id>\" [for <target>] to <number>",
      "set rotation of screen [element] \"<id>\" [for <target>] to <degrees>",
      "set hover_circle of screen [element] \"<id>\" [for <target>] to <radius> [color \"#RRGGBB\"]"
    ],
    desc: {
      ru: "Клиентские трансформации, привязка к курсору, круг при наведении и покадровая анимация спрайтов без нагрузки на сервер:\n• `scale <N>` (0.1–10.0) — масштаб элемента (`image`, `text`, `box`).\n• `hover_scale <N>` (`hscale`) — автоматическое увеличение при наведении курсора на клиенте.\n• `rotate <deg>` (`rotation`) — поворот элемента на заданный угол в градусах.\n• `follow cursor` — элемент автоматически следует за курсором мыши на экране (управляется через `show` / `hide`).\n• `hover_circle <R>` и `hover_color #RRGGBB` — при наведении на элемент клиент рисует полупрозрачный тактический круг радиуса `R` вокруг него (можно менять на лету через `set hover_circle ... to <R> [color \"#...\"]`, `0` — выключить).\n• `frames <N>` и `fps <N>` у `image` — клиентская анимация спрайтшита.\n• `set scale` и `set rotation` — динамическое изменение масштаба и угла на лету.",
      en: "Client-side transforms, cursor follower, hover circle, and spritesheet animation with zero server overhead:\n• `scale <N>` (0.1–10.0) — scales `image`, `text`, or `box`.\n• `hover_scale <N>` (`hscale`) — automatic hover zoom on the client.\n• `rotate <deg>` (`rotation`) — rotates around element center.\n• `follow cursor` — element follows the mouse cursor on screen (toggle via `show` / `hide`).\n• `hover_circle <R>` & `hover_color #RRGGBB` — draws a translucent tactical radius circle on hover (dynamic `set hover_circle ... to <R> [color \"#...\"]`, `0` disables).\n• `frames <N>` and `fps <N>` on `image` — client-side spritesheet playback.\n• `set scale` / `set rotation` — dynamically update scale or angle."
    },
    example: `# Иконка с увеличением при наведении и анимированный спрайтшит огня (4 кадра, 10 FPS)
open screen "Арена" to player:
\timage "game:textures/gui/btn_play.png" at 0 40 size 48x48 texture 48x48 hover_scale 1.15 run Start() keep open
\timage "game:textures/gui/fire_sheet.png" at 0 -20 size 32x32 texture 128x32 frames 4 fps 10 id fire
\timage "game:textures/gui/arrow.png" at 0 0 size 16x16 texture 16x16 rotate 45 id arrow

# Повернуть стрелу на лету
set rotation of screen "arrow" for player to 135
set scale of screen "arrow" for player to 1.3`,
    since: "0.8.3", related: ["screen-animate", "screen-box", "screen-gui-fx"]
  },
  {
    id: "target-varlist", category: "targets",
    name: { ru: "Список игроков в цели ({list::*})", en: "Player list target ({list::*})" },
    syntax: [
      "<action> ... to|for {list::*}",
      "<action> ... to|for {-local-list::*}"
    ],
    desc: {
      ru: "Любую переменную-список с никами игроков (или объектами `player`) можно передавать **напрямую как цель** любого эффекта — без `loop`! Онлайн-игроки из списка выбираются автоматически с дедупликацией. Ускоряет групповые рассылки и кооп-скрипты.",
      en: "Any list variable containing player names/objects can be passed **directly as a target** to any effect without a `loop`. Online players are resolved and deduplicated automatically."
    },
    example: `# Отправка сообщения, звука и обновление экрана всей команде в одну строку
send "&aВолна началась!" to {-team::*}
play sound entity.player.levelup to {-team::*} with volume 0.5 pitch 1.3
set position of screen element "boss" for {-team::*} to 100 -20`,
    since: "0.8.3", related: ["target-all", "target-named", "list-operations"]
  },
  {
    id: "expr-newline", category: "expressions",
    name: { ru: "Перенос строки (%nl% / %newline%)", en: "Newline placeholder (%nl% / %newline%)" },
    syntax: [
      "%nl%",
      "%newline%",
      "\\n"
    ],
    desc: {
      ru: "Вставляет перенос на новую строку в **любом тексте** по всему ScriptCraft: в `tooltip`, `text` на экранах и HUD, `send` / `broadcast`, `set lore`, `create hologram`, а также при склейке строк в переменных. Работают и `%nl%` / `%newline%`, и классический `\\n`.",
      en: "Inserts a line break in **any text** across ScriptCraft: `tooltip`, screen/HUD `text`, `send` / `broadcast`, `set lore`, `create hologram`, and string variables. Both `%nl%` / `%newline%` and `\\n` are supported."
    },
    example: `# Многострочный тултип, текст на экране, лор и сообщение в чат
button "&aСтарт" at 0 0 tooltip "&aЗапустить волну &7(Space)%nl%&bВо время волны: x1 / x2"
text "&6Первая строка%nl%&7Вторая строка" at 0 -20 anchor center shadow
send "&eСтрока 1%newline%&aСтрока 2" to player
set lore of player's tool to "&6Редкий меч%nl%&7Урон: &c+15"`,
    since: "0.8.3", related: ["expr-colors", "eff-open-screen", "eff-item-lore-enchant", "eff-hologram"]
  },
  {
    id: "eff-player-animation", category: "effects",
    name: { ru: "Анимации игрока (PlayerAnimator + Bendy-lib)", en: "Player Animations (PlayerAnimator + Bendy-lib)" },
    syntax: [
      "play [player] animation \"<id>\" [on|of <target>] [for|to <viewers>] [first person|first person only|third person|no first person] [speed <N>] [fade <ticks>]",
      "stop [player] animation [on|of <target>] [for|to <viewers>] [fade <ticks>]"
    ],
    desc: {
      ru: "Проигрывает или останавливает 3D-анимацию модели игрока через опциональные клиентские библиотеки **PlayerAnimator** и **Bendy-lib** (сгибание конечностей).\n• **Загрузка из ресурсов**: положите файл анимации `.json` (формат Emotecraft / GeckoLib / Blockbench player animation) в `scriptcraft/resources/assets/<namespace>/player_animation/<name>.json` (или `player_animations/<name>.json`) и выполните `/sc reload resources` — файл синхронизируется клиентам и подхватывается сразу без перезагрузки ресурспаков! Если namespace не указан (`\"wave\"`), используется `scriptcraft:wave`.\n• `on|of <цель>` — на чьей модели проиграть анимацию (`player`, `targeted player`, `all players`, `{-team::*}`; по умолчанию `player`).\n• `for|to <зрители>` — кто увидит анимацию (`for player` — только один игрок, `for all players` — все; по умолчанию все игроки в том же мире).\n• `first person` (по умолчанию) / `no first person` (`without first person`) / `first person <bool>` — показывать ли анимацию рук и тела самому игроку от первого лица.\n• `speed <N>` (`0.05`–`10.0`, по умолчанию `1.0`) — множитель скорости.\n• `fade <тики>` (`0`–`40`, по умолчанию `4`) — плавный вход/выход между позами.\nДля Emotecraft используйте совместимый JSON v3. Для более новых JSON загрузчик пробует версию 3, новые поля могут не поддерживаться. Бинарные файлы `.emotecraft` напрямую не читаются.",
      en: "Plays or stops a 3D player model animation via optional client libraries **PlayerAnimator** and **Bendy-lib** (smooth limb bending).\n• **Loading from resources**: place `.json` animation files in `scriptcraft/resources/assets/<namespace>/player_animation/<name>.json` (or `player_animations/<name>.json`) and run `/sc reload resources` — synced to clients and hot-loaded without a full resourcepack reload. Omitting namespace (`\"wave\"`) defaults to `scriptcraft:wave`.\n• `on|of <target>` — player(s) whose model animates (default `player`).\n• `for|to <viewers>` — who sees the animation (`for player`, `for all players`; defaults to all players in the same world).\n• `first person` (default) / `no first person` (`without first person`) / `first person <bool>` — toggle first-person rendering.\n• `speed <N>` (`0.05`–`10.0`, default `1.0`) and `fade <ticks>` (`0`–`40`, default `4`).\nFor Emotecraft use compatible v3 JSON. Newer JSON is tried as v3 and newer fields may be unsupported. Binary `.emotecraft` files are not read directly."
    },
    example: `# Помахать рукой (видят все вокруг и сам игрок от первого лица)
command /wave:
\tplay animation "myanim:wave" on player

# Удар мечом быстрее обычного, без показа от первого лица
play animation "combat:slash" on player no first person speed 1.4 fade 3 for all players

# Проиграть анимацию на цели в прицеле только для самого игрока
play animation "emotes:dance" on targeted player for player first person false

# Плавно остановить анимацию за 6 тиков
command /stopanim:
\tstop animation of player fade 6`,
    since: "0.8.8", related: ["eff-cancel","studio-anim-editor", "studio-libs-and-colors", "cmd-reload", "target-varlist"]
  },
  {
    id: "studio-anim-editor", category: "commands",
    name: { ru: "3D-редактор анимаций игрока в Студии", en: "3D Player Animation Editor in Studio" },
    syntax: [
      "Studio (F3 + ~) -> Player Animation"
    ],
    desc: {
      ru: "Полноценный встроенный 3D-редактор анимаций модели игрока уровня Blockbench прямо внутри Студии ScriptCraft:\n• **Векторные иконки, дерево костей/каналов и перенос кадров (v1.5.8)**: все иконки заменены на чёткий вектор `StudioIcons`; каждая кость в таймлайне раскрывается стрелкой `▸`/`▾` и показывает каналы `Rot / Pos / Scale / Bend / Pivot` прямо под собой (с вертикальным скроллбаром и полосами удержания); кадры любой конечности можно скопировать в другую через меню **`В кость ▾`** (с переключателем **`Зеркально`**) или умным **`Ctrl+V`** / **`Ctrl+Shift+V`**.\n• **Центр вращения (`Pivot [P]`), `Авто-кадры` (Auto-Hold) и иерархия торса (v1.5.8)**: инструмент **`[P] Pivot`** с пресетами (`Стопы / Пояс / Грудь / Сустав / Центр / Край`) и исправленным вращением корневой кости `BODY`; тумблер **`Авто-кадры`** (ВКЛ по умолчанию) автоматически фиксирует пустые удерживающие кадры у конечностей; опция **`Вести голову и руки за торсом`** (`torsoParenting`) заставляет голову и руки двигаться и поворачиваться вместе с торсом как в редакторе, так и в игре.\n• **Рабочий 1P-вид, Фантомные блоки с Geo-анимациями, живой фон мира, плащ и пропы (v1.5.8)**: исправлен перспективный вид от 1-го лица (**`1P`**); окно **Фантомных блоков** позволяет захватить окружение **3×3×3** вокруг игрока в 1 клик или поставить любой ванильный/кастомный/GeckoLib-блок и проигрывать его анимацию синхронно с таймлайном; кнопка **Мир** делает фон вьюпорта прозрачным (поверх живого мира); исправлено движение плаща (теперь следует за торсом в анимациях) и добавлены тумблеры показа/скрытия **плаща** и **привязанных 3D-пропов**.\n• **Динамический хитбокс игрока во время анимации (`dynamicHitbox`, v1.5.8)**: тумблер **«Динам. хитбокс»** в Инспекторе включает пересчёт физического AABB-хитбокса, его смещения, мирового поворота (по `yBodyRot`) и высоты глаз (`eyeHeight`) на сервере и клиенте в реальном времени по позе костей (включая `BODY` сдвиг/поворот, Pivot, Torso Parenting, Bendy-lib и Scale) с зелёной 3D-рамкой превью в редакторе и автоматическим сбросом при остановке (`stop animation`), окончании или переходе на другую анимацию.\n• **EmoteCraft / SPE, `SMOOTH`-сплайн, `loopBlendTicks` и тест «В игре»**: каноническая интерполяция Bendy-lib, масштабирование частей тела (`[S]`), плавность цикла `loopBlendTicks`, перетаскиваемый жёлтый маркер конца `endTick`, автопереход `Transition to` и меню теста (`для себя / для всех`, `с 1P-руками / без рук`).",
      en: "Full-featured Blockbench-class 3D player animation editor built right into ScriptCraft Studio:\n• **Vector Icons, Collapsible Bone/Channel Tree & Cross-Limb Keyframe Copy (v1.5.8)**: all icons upgraded to crisp `StudioIcons` NanoVG vectors; every bone expands/collapses directly in the timeline (`▸`/`▾`) to show `Rot / Pos / Scale / Bend / Pivot` channels underneath (with a vertical scrollbar and hold-span bars); copy frames to any other limb via the **`To bone ▾`** dropdown (with **`Mirrored`** toggle) or smart **`Ctrl+V`** / **`Ctrl+Shift+V`**.\n• **Rotation Pivot Tool (`[P]`), `Auto-Hold` Keyframes & Torso Parenting (v1.5.8)**: **`[P] Pivot`** gizmo with quick presets (`Feet / Waist / Chest / Joint / Mid / End`) and fixed `BODY` rotation origin; **`Auto-Hold`** toggle (ON by default) automatically stamps unchanged hold frames on limbs when moving global bones; optional **`Parent Head/Arms`** (`torsoParenting`) makes head and arms inherit torso rotation and translation in both Editor preview and live gameplay.\n• **Fixed 1st-Person (`1P`), Phantom Blocks with Synced Geo Animations, Live World Backdrop, Cape & Props (v1.5.8)**: fixed the true perspective **`1P`** eye camera; **Phantom Blocks** captures a **3×3×3** slice of the real world around you in 1 click or spawns vanilla/custom/GeckoLib blocks with timeline-synced block animations; **World Backdrop** turns the viewport transparent over the live Minecraft world; fixed cape motion during animations via torso attachment and added show/hide toggles for both **cape** and **attached 3D props**.\n• **Dynamic Player Hitbox During Animation (`dynamicHitbox`, v1.5.8)**: toggle **Dynamic Hitbox** in the Inspector to continuously update the player's physical AABB, offset, world-facing rotation (`yBodyRot`), and `eyeHeight` on both server and client from live bone transforms (including `BODY` offsets/rotations, Pivot, Torso Parenting, Bendy-lib, and Scale), complete with a green 3D wireframe preview in the editor and automatic reset on `stop animation`, completion, or animation switch.\n• **EmoteCraft / SPE, `SMOOTH` Spline, `loopBlendTicks` & In-Game Test Menu**: canonical Bendy-lib interpolation, per-part scaling (`[S]`), smooth loop crossfades (`loopBlendTicks`), draggable yellow `endTick` marker, `Transition to` auto-chaining, and 4-mode live test dropdown."
    },
    example: {
      ru: `# 1. В 3D-аниматоре выберите Easing "SMOOTH" для плавных движений
#    и инструмент [S] Scale для изменения размера частей тела.
# 2. В инспекторе укажите "Переход на анимацию: scriptcraft:combat_idle" и Blend: 8t.
# 3. Сохраните (Ctrl+S) и запустите из скрипта — после конца draw_sword
#    персонаж автоматически плавно перейдёт в combat_idle:
command /ready:
	play animation "scriptcraft:draw_sword" on player for all players first person`,
      en: `# 1. In the 3D Animator, pick "SMOOTH" easing for spline motion
#    and use [S] Scale to resize individual body parts.
# 2. In the Inspector, set "Transition to: scriptcraft:combat_idle" with Blend: 8t.
# 3. Save (Ctrl+S) and play from a script — once draw_sword ends,
#    the player automatically crossfades into combat_idle:
command /ready:
	play animation "scriptcraft:draw_sword" on player for all players first person`
    },
    since: "0.8.8", related: ["eff-player-animation", "studio-libs-and-colors", "screen-gui-builder"]
  },
  {
    id: "screen-entity-player", category: "screen",
    name: { ru: "3D-рендер сущностей, игроков и скинов (entity / player / skin)", en: "3D Entity, Player & Skin Render (entity / player / skin)" },
    syntax: [
      "player [\"<nick|URL|resource|preset|%player%>\"] [at <X> <Y>] [size <W>x<H>] [scale <S>] [model auto|slim|wide] [overlay|no overlay] [translucent [true|false]] [cape \"<file|URL|nick>\"] [glow \"<file|URL>\"] [layers \"<file|URL,...>\"] [skin_fps <1..60>] [spin [left|right] [speed <deg>]] [look cursor | look at <X> <Y> | yaw <Y> [pitch <P>]] [walk] [sneaking] [baby] [weapon <id>] [helmet <id>] [chestplate <id>] [leggings <id>] [boots <id>] [clip] [id <id>] [tooltip \"...\"] [run ...]",
      "skin \"<nick | https://... | ns:textures/skins/file.png | preset_id>\" [at <X> <Y>] [size <W>x<H>] [scale <S>] [model auto|slim|wide] [translucent] [cape \"...\"] [glow \"...\"] [layers \"...\"] [skin_fps <N>] [spin left|right speed <N>] [look cursor | look at <X> <Y>]",
      "entity \"<ns:entity_id>\" [at <X> <Y>] [size <W>x<H>] [scale <S>] [spin [left|right] [speed <deg>]] [look cursor | look at <X> <Y> | yaw <Y> [pitch <P>]] [nbt \"{...}\"] [baby] [walk] [weapon <id>] [helmet <id>] [clip] [id <id>]"
    ],
    desc: {
      ru: "Рендерит живые 3D-модели игроков, кастомных скинов и любых ванильных/модовых сущностей прямо в `open screen` и `create hud`:\n• **5 источников скинов**: свой скин зрителя (`\"%player%\"`), **никнейм** (`\"Notch\"`, `\"ElgerElg\"` — из таб-листа или асинхронно через Mojang API с дисковым кэшем), **прямая ссылка** (`\"https://.../skin.png\"`), **файл из ресурсов** (`\"gecko:textures/skins/commander.png\"`) или **пресет `define skin`** (`\"gecko:phantom_hd\"`). Полная поддержка **HD-скинов** (`128×128`, `256×256`, `512×512`, `1024×1024`) и авто-конвертация старых `2:1` скинов (`64×32`, `128×64`...).\n• **Модель Alex / Steve, полупрозрачность, слои, свечение и плащи**: `model auto|steve|alex`, `translucent` (полупрозрачный alpha-канал для призраков/визоров), `cape \"...\"` (плащ и элитры), `glow \"...\"` (светящийся в темноте слой), `layers \"...\"` (наложение РП-одежды поверх базового скина) и `skin_fps <1..60>` (покадровая анимация вертикального спрайтшита).\n• **В визуальном редакторе GUI/HUD и Studio**: в инспекторе `Player` доступны быстрые кнопки источника (`Self / Ник / Файл / URL / Def`), переключатель `Alpha`, поля `Cape`, `Glow`, `Layr`, `FPS`, перетаскивание PNG-скина из проводника сразу как 3D-виджета, а при открытии любого PNG скина в проводнике Studio — интерактивный просмотр **`2D PNG / 3D Steve / 3D Alex`**.\n• **Вращение, взгляд и экипировка**: `spin left|right speed <N>`, `look cursor`, `look at <X> <Y>`, `yaw`/`pitch`/`roll`, `weapon`, `offhand`, `helmet`, `chestplate`, `leggings`, `boots`, `walk`, `sneaking`, `baby`, `clip`, `nbt \"{...}\"`.",
      en: "Renders live 3D players, custom skins, and any vanilla or modded entity inside `open screen` and `create hud`:\n• **5 Skin Sources**: viewer's own skin (`\"%player%\"`), **nickname** (`\"Notch\"`, `\"ElgerElg\"` via tablist or disk-cached Mojang API), **direct HTTP/HTTPS URL** (`\"https://.../skin.png\"`), **resource file** (`\"gecko:textures/skins/commander.png\"`), or **`define skin` preset** (`\"gecko:phantom_hd\"`). Full native support for **HD skins** (`128×128`, `256×256`, `512×512`, `1024×1024`) and proportional `2:1` legacy skin conversion (`64×32`, `128×64`...).\n• **Alex / Steve, Alpha Translucency, Layers, Glow & Capes**: `model auto|steve|alex`, `translucent` (alpha-blended visors/ghosts), `cape \"...\"` (cape & elytra), `glow \"...\"` (fullbright emissive layer), `layers \"...\"` (RP clothing composited over the base skin), and `skin_fps <1..60>` (animated vertical sprite-sheet FPS).\n• **In Visual GUI/HUD Editor & Studio**: quick source buttons (`Self / Nick / File / URL / Def`), `Alpha` toggle, `Cape`, `Glow`, `Layr`, `FPS` fields, drag-and-drop skin PNGs onto canvas as 3D `player` widgets, and interactive **`2D PNG / 3D Steve / 3D Alex`** preview when opening any skin PNG in Studio Explorer.\n• **Spin, Look & Gear**: `spin left|right speed <N>`, `look cursor`, `look at <X> <Y>`, `yaw`/`pitch`/`roll`, `weapon`, `offhand`, `helmet`, `chestplate`, `leggings`, `boots`, `walk`, `sneaking`, `baby`, `clip`, and `nbt \"{...}\"`."
    },
    example: {
      ru: `command /profile:
	open screen "Профиль героя" to player:
		box at 0 0 size 280x170 color #E60F172A border #FF38BDF8 radius 8 shadow layer 0
		# Свой персонаж с наложенным РП-жилетом и плащом следит за курсором
		player "%player%" layers "gecko:textures/skins/tac_vest_layer.png" cape "gecko:textures/capes/scriptcraft_cape.png" at -84 6 size 80x120 scale 38 look cursor id hero layer 2
		# HD 128x128 полупрозрачный скин со светящимся визором
		player "gecko:textures/skins/phantom_agent.png" model alex translucent glow "gecko:textures/skins/commander_glow.png" at 0 6 size 76x115 spin right speed 35 layer 2
		# Скин по нику игрока
		player "Notch" model steve at 84 6 size 76x115 look cursor layer 2`,
      en: `command /profile:
	open screen "Hero Profile" to player:
		box at 0 0 size 280x170 color #E60F172A border #FF38BDF8 radius 8 shadow layer 0
		# Viewer's own character wearing an RP tactical vest layer and custom cape
		player "%player%" layers "gecko:textures/skins/tac_vest_layer.png" cape "gecko:textures/capes/scriptcraft_cape.png" at -84 6 size 80x120 scale 38 look cursor id hero layer 2
		# HD 128x128 translucent phantom skin with glowing visor
		player "gecko:textures/skins/phantom_agent.png" model alex translucent glow "gecko:textures/skins/commander_glow.png" at 0 6 size 76x115 spin right speed 35 layer 2
		# Skin by player nickname
		player "Notch" model steve at 84 6 size 76x115 look cursor layer 2`
    },
    since: "0.8.8", related: ["struct-define-skin", "eff-player-skins", "expr-player-skin", "eff-open-screen", "screen-gui-builder", "hud-create"]
  },
  {
    id: "screen-gui-builder", category: "screen",
    name: { ru: "Визуальный редактор экранов (GUI Builder) в Студии", en: "Visual GUI Screen Builder in Studio" },
    syntax: [
      "Studio (F3 + ~) -> GUI"
    ],
    desc: {
      ru: "Встроенный визуальный WYSIWYG-редактор экранов прямо внутри Студии (`F3 + ~`):\n• Автоматически находит все блоки `open screen`, `create hud` и `create world screen` в открытом `.sc` файле и разделяет их на отдельные экраны.\n• **Обновлённая панель «Слои» и группировка элементов (v1.5.0)**: крупные чёткие векторные иконки в стиле Проводника (`NanoVG`) для каждого типа элементов, видимости и замка; создание папок-групп (`+Группа`), сворачивание, массовая блокировка/скрытие/включение Drag & Drop всей группы в один клик, перетаскивание элементов в группу и кнопка быстрого извлечения элемента наружу; в Инспекторе (вкладка `Action`) добавлена карточка **«Группа и Drag & Drop»** (`group`, `draggable`, `drag_handle`).\n• **Инспектор дизайна и эффектов**: для `bar` — выбор из 8 форм (`rect`, `pill`, `segmented`, `chevron`, `ring`, `radial`, `arc`, `framed`), `Segs`/`Thk`, 5 цветов (`Fill`/`Grad`/`Bg`/`Bord`/`Trail`), скругление и 6 эффектов (`Smooth`, `Trail`, `Shimmer`, `Stripes`, `Pulse<25%`, `Glow`); для `slider`, `toggle`, `input`, `button` и `slot` — выбор стиля, цвета бегунка/трека/фокуса и рамки (работают 1-в-1 в Vanilla и NanoVG). Ошибка одного элемента изолируется красной рамкой и больше не ломает открытие Studio.\n• **Инспектор 3D-рендеров и списков**: настройка скина (ник / URL / ресурс), Alex/Steve, вращения, взгляда за курсором и визуальный конструктор строк списка.\n• **Раскрываемые текстовые поля (`⤢`)**, **`Ctrl+Z` / `Ctrl+Y`** и **совместное редактирование GUI (`liveEdit`)**.",
      en: "Built-in WYSIWYG screen builder inside Studio (`F3 + ~`):\n• Automatically parses all `open screen`, `create hud`, and `create world screen` blocks in any `.sc` script into selectable screens.\n• **Upgraded Layers Dock & Element Grouping (v1.5.0)**: crisp Explorer-style `NanoVG` vector icons for every element kind, visibility eye, and lock; collapsible element group folders (`+Group`) with one-click group lock/hide/Drag & Drop toggles, drag-and-drop into/out of groups, and quick eject buttons; plus a **Group & Drag & Drop** card (`group`, `draggable`, `drag_handle`) in the Properties Action tab.\n• **Expanded Design & Effects Inspector**: for `bar` — 8 shapes (`rect`, `pill`, `segmented`, `chevron`, `ring`, `radial`, `arc`, `framed`), `Segs`/`Thk`, 5 color swatches, corner radius, and 6 effects; for `slider`, `toggle`, `input`, `button`, and `slot` — visual style dropdowns plus knob/track/focus/box swatches matching Vanilla and NanoVG 1-to-1. Per-element render errors are isolated into an error frame so Studio always stays usable.\n• **3D Render & List Row Inspector**: configure skin source, Alex/Steve model, spin, cursor look target, and rich list rows.\n• **Expandable string fields (`⤢`)**, **`Ctrl+Z` / `Ctrl+Y`**, and **collaborative GUI editing (`liveEdit`)**."
    },
    example: `# Любой блок open screen в .sc сразу открывается в визуальном GUI-редакторе Студии:
command /menu:
\topen screen "Главное меню" to player:
\t\tbox at 0 0 size 240x150 color #CC0F172A gradient #CC1E293B radius 8 shadow layer 0 id bg
\t\ttext "&6&lГЛАВНОЕ МЕНЮ" at 0 -56 anchor center shadow layer 2 id title
\t\tbutton "&aИграть" at 0 0 size 120x22 anchor center run StartGame(player) layer 3 id btn_play`,
    since: "0.8.8", related: ["eff-open-screen", "screen-box", "cfg-studioLiveEdit", "studio-libs-and-colors"]
  },
  {
    id: "studio-libs-and-colors", category: "commands",
    name: { ru: "Статус библиотек и цвет редактора в Студии", en: "Studio Library Status & Editor Color Palette" },
    syntax: [
      "Studio (F3 + ~) -> Settings"
    ],
    desc: {
      ru: "В настройках Студии (`⚙`) доступны диагностика подключённых интеграций и персонализация совместной работы:\n• **Библиотеки и интеграции**: показывает в реальном времени, загружены ли на клиенте `PlayerAnimator` и `Bendy-lib` (с версией мода), а также какой режим поддержки `LuckPerms` активен на сервере (`мод`, `плагин`, `мод и плагин`, `api` или `нет`).\n• **Палитра цвета редактора**: выбор из 12 цветов (или авто-цвет `A`), которым ваш курсор, выделение текста и рамка выбранного элемента в GUI-редакторе отображаются у всех остальных участников сессии.",
      en: "Studio Settings (`⚙`) includes live integration diagnostics and co-editing customization:\n• **Libraries & Integrations**: displays live status and version for client-side `PlayerAnimator` and `Bendy-lib`, plus the server's active `LuckPerms` mode (`mod`, `plugin`, `mod and plugin`, `api`, or `no`).\n• **Editor Color Palette**: 12 swatches (including Auto `A`) synced live so other editors see your chosen color on carets, text selections, and GUI Builder element frames."
    },
    example: `# Проверка прав LuckPerms и запуск анимации PlayerAnimator в одном скрипте:
command /vipwave:
\tif player has permission "server.vip":
\t\tplay animation "vip:royal_wave" on player for all players first person
\telse:
\t\tsend "&cНужна привилегия VIP!" to player`,
    since: "0.8.8", related: ["eff-player-animation", "screen-gui-builder", "cfg-studioLiveEdit", "cmd-journal"]
  },
  {
    id: "eff-leash", category: "effects",
    name: { ru: "Настраиваемый поводок (сущность/игрок ↔ сущность/игрок или блок)", en: "Configurable Leash (Entity/Player ↔ Entity/Player or Block)" },
    syntax: [
      "leash <entity/player> to <entity/player> [length <N>] [min_length <N>] [strength <N>] [break <N> | unbreakable] [color <#HEX>] [width <N>] [sag <N>] [two_way] [drop_lead]",
      "leash <entity/player> to targeted block [length <N>] [color <#HEX>] [knot true|false] ...",
      "leash <entity/player> to block at <X> <Y> <Z> [length <N>] ...",
      "leash <entity/player> to location <location> [length <N>] ...",
      "set leash <length|min_length|strength|break|color|width|sag|two_way|knot> of <entity/player> to <value>",
      "unleash <entity/player>",
      "clear all leashes"
    ],
    desc: {
      ru: "Универсальная механика 3D-поводка, работающая с **любыми сущностями и игроками** (игрок ↔ игрок, моб ↔ игрок, игрок ↔ блок/забор, лодка/стойка ↔ сущность):\n• **Настоящий 3D-рендер верёвки и узла** в мире (от 1-го и от 3-го лица) с учётом освещения и провисания + плавная клиент-серверная физика натяжения для игроков без рывков.\n• **Гибкие настройки поводка**:\n  – `length <N>` — макс. длина до натяжения (по умолчанию `6.0`); `min_length <N>` — мин. дистанция (режим жёсткой штанги).\n  – `strength <N>` (`pull` / `stiffness`) — упругость натяжения (`0` — только визуальная верёвка без тяги, `1.0` — обычная, `2.5` — жёсткая цепь).\n  – `break <N>` / `breakable` / `unbreakable` — дистанция обрыва со звуком и событием `on leash break:` (по умолчанию не рвётся).\n  – `two_way` (`bidirectional`) — обоюдная тяга 50/50 (например, два игрока скованы одной цепью).\n  – `color <#RRGGBB>` (или `chain`, `gold`, `blue`, `red`), `width <N>` (толщина `0.2..6`), `sag <N>` (провисание `0..4`), `knot` (3D-узел на блоке), `drop_lead` (выпадение предмета поводка при обрыве).\n• Все свойства можно менять на лету через `set leash <свойство> of <цель> to ...`.",
      en: "Universal 3D leash tether working on **any entities and players** (player ↔ player, mob ↔ player, player ↔ block/fence, boat/stand ↔ entity):\n• **Authentic 3D sagging rope & block-knot rendering** (1st-person and 3rd-person with world lighting) paired with smooth client-predicted spring physics for players.\n• **Configurable parameters**:\n  – `length <N>` — max slack length (default `6.0`); `min_length <N>` — min strut distance.\n  – `strength <N>` (`pull` / `stiffness`) — pull tension (`0` = visual-only rope, `1.0` = normal, `2.5` = heavy chain).\n  – `break <N>` / `breakable` / `unbreakable` — snap distance triggering `on leash break:` (unbreakable by default).\n  – `two_way` (`bidirectional`) — mutual 50/50 tension between two entities/players.\n  – `color <#RRGGBB>` (or `chain`, `gold`, `blue`, `red`), `width <N>` (`0.2..6`), `sag <N>` (`0..4`), `knot`, `drop_lead`.\n• Live-adjustable via `set leash <prop> of <target> to ...`."
    },
    example: `# Конвой / наручники между игроками + привязка к столбу по команде:
command /cuff <player>:
\tif arg-1 is leashed:
\t\tunleash arg-1
\t\tsend "&aВы сняли конвой с %arg-1%" to player
\telse:
\t\tleash arg-1 to player length 4.5 strength 1.6 color #94A3B8 width 1.3 sag 0.4
\t\tsend "&eВы взяли %arg-1% на стальной трос!" to player

command /tiepost:
\tleash targeted entity to targeted block length 5 break 14 drop_lead`,
    since: "0.8.8", related: ["event-leash-break", "cond-leashed", "expr-leash"]
  },
  {
    id: "event-leash-break", category: "events",
    name: { ru: "Обрыв поводка (on leash break)", en: "Leash Break Event (on leash break)" },
    syntax: [
      "on leash break:"
    ],
    desc: {
      ru: "Срабатывает, когда настраиваемый поводок рвётся из-за превышения дистанции `break <N>` или разрушения опорного блока. Плейсхолдеры: `%victim%` (кто отвязался), `%holder%` (ник держателя, тип сущности или `block`), `%player%` (участник-игрок).\nОтменить можно разрыв по расстоянию. Разрушение опоры только регистрируется.",
      en: "Fires when a custom leash snaps due to exceeding `break <N>` distance or breaking its anchor block. Placeholders: `%victim%` (unleashed entity/player), `%holder%` (holder name, entity id, or `block`), `%player%`.\nDistance-based breaks are cancellable. Anchor destruction is only reported."
    },
    example: `on leash break:
\tsend "&cПоводок с %victim% оборвался! (держатель: %holder%)" to player`,
    since: "0.8.8", related: ["eff-cancel","eff-leash", "cond-leashed", "expr-leash"]
  },
  {
    id: "cond-leashed", category: "conditions",
    name: { ru: "Проверка поводка (is leashed)", en: "Leashed Check (is leashed)" },
    syntax: [
      "<entity/player> is leashed",
      "<entity/player> is not leashed"
    ],
    desc: {
      ru: "Проверяет, привязана ли сущность или игрок поводком (поддерживает как кастомные поводки `leash`, так и ванильные поводки мобов).",
      en: "Checks whether a player or entity is currently tethered by a custom or vanilla leash."
    },
    example: `if player is leashed:
\tsend "&eДержатель поводка: &f%leash holder of player%" to player`,
    since: "0.8.8", related: ["eff-leash", "expr-leash", "event-leash-break"]
  },
  {
    id: "expr-leash", category: "expressions",
    name: { ru: "Свойства поводка и созданной сущности", en: "Leash Properties & Last Spawned Entity" },
    syntax: [
      "leash length of <entity/player>",
      "leash distance of <entity/player>",
      "leash holder of <entity/player>",
      "leash anchor of <entity/player>",
      "last spawned entity",
      "uuid of last spawned entity",
      "uuid of targeted entity"
    ],
    desc: {
      ru: "Выражения для работы с поводками и сущностями:\n• `leash length of ...` — максимальная длина поводка (число).\n• `leash distance of ...` — текущая дистанция натяжения в блоках.\n• `leash holder of ...` — имя игрока-держателя, ID типа сущности или `\"block\"`.\n• `leash anchor of ...` — локация точки крепления поводка.\n• `last spawned entity` и `uuid of last spawned entity` — ссылка на только что созданную через `spawn entity` сущность (UUID можно сохранить в `{переменную}` и передавать в `leash {pet} to player`!).",
      en: "Expressions for inspecting leashes and spawned entities:\n• `leash length of ...` — configured max rope length.\n• `leash distance of ...` — live distance to anchor in blocks.\n• `leash holder of ...` — holder player name, entity type ID, or `\"block\"`.\n• `leash anchor of ...` — anchor `location`.\n• `last spawned entity` & `uuid of last spawned entity` — references the entity created by `spawn entity` (storing its UUID in `{var}` lets you pass `{var}` directly to `leash`, `unleash`, or `push`!)."
    },
    example: `command /petwolf:
\tspawn entity "minecraft:wolf" at player named "&bВерный Пёс" with health 40
\tset {pet::%player%} to uuid of last spawned entity
\tleash last spawned entity to player length 5 color #38BDF8`,
    since: "0.8.8", related: ["eff-leash", "cond-leashed", "event-leash-break"]
  }
,
  {
    id: "define-entity", category: "structures",
    name: { ru: "Кастомные 3D-мобы, боссы, турели и транспорт (define entity)", en: "Custom 3D Mobs, Bosses, Turrets & Vehicles (define entity)" },
    syntax: [
      "define entity <id>:\n\tname: \"<name>\"\n\tai: hostile|passive|turret|vehicle|none\n\tmodel: \"<ns:model>\"\n\ttexture: \"<ns:textures/entity/texture.png>\"\n\tanimation: \"<ns:animations>\"\n\tidle_animation: \"idle\"\n\twalk_animation: \"walk\"\n\tattack_animation: \"attack\"\n\tdeath_animation: \"death\"\n\tspawn_animation: \"roar\"\n\thealth: <N>\n\tspeed: <N>\n\tdamage: <N>\n\tattack_range: <N>\n\tfollow_range: <N>\n\thitbox: <W>x<H>\n\tscale: <N>\n\tglow: true|false\n\tparticle_bone: \"<locator=particle>\"\n\tspawn_egg: true | \"<#HEX1 #HEX2>\"\n\t# Vehicle properties (v1.4.4–1.4.5, when ai: vehicle or seats:)\n\tvehicle_type: car|boat|aircraft|hover\n\tmount_y: <N>\n\tseats: \"driver <x> <y> <z>; passenger <x> <y> <z> [shoot] [bone=<name>]\"\n\tmax_speed: <N>\n\treverse_speed: <N>\n\tacceleration: <N>\n\tbraking: <N>\n\tturn_speed: <N>\n\tstep_height: <N>\n\twater_float: true|false"
    ],
    desc: {
      ru: "Объявляет полноценную 3D-сущность в формате Blockbench / GeckoLib (`.geo.json` + `.animation.json`) **вообще без лимита слотов** и без перезапуска игры при добавлении новых видов!\n• **Режимы ИИ (`ai:`)**: `hostile` (агрессивный моб/босс), `passive` (мирный), `turret` (неподвижная 3D-турель с авто-наведением и стрельбой по враждебным мобам), `vehicle` (управляемый многоместный 3D-транспорт — машина, лодка, вертолёт или ховеркрафт), `none` (статичный 3D-декор/статуя).\n• **Транспорт и физика (v1.4.4–1.4.5)**: задайте `ai: vehicle`, профиль `vehicle_type` (`car` / `boat` / `aircraft` / `hover`), посадочные места `seats` (`driver`, `passenger`, `shoot`, `bone=...`) и параметры динамики (`max_speed`, `reverse_speed`, `acceleration`, `braking`, `turn_speed`, `step_height`, `water_float`, `mount_y`). Машины автоматически едут по клавишам WASD/Space водителя с инерцией и безопасной высадкой! Подробнее — см. **`struct-multiseat-vehicle`**.\n• **Авто-создание яйца призыва (`spawn_egg:`, v1.2.0)**: добавьте `spawn_egg: true` или `spawn_egg: \"#0F172A #38BDF8\"` прямо в `define entity` — мод автоматически создаст предмет `<id>_spawn_egg` с двухцветной окраской без отдельного `define item`!\n• **Светящиеся текстуры (`_glowmask.png`)**: если рядом с `cyber_guardian.png` положить `cyber_guardian_glowmask.png`, светящиеся части рендерятся в полной яркости в темноте и с шейдерами.\n• **Партиклы из костей/локаторов**: `particle_bone: \"core_locator=end_rod\"` (а также `particle_effects` и `sound_effects` прямо внутри `.animation.json`!) спавнят частицы в точных мировых 3D-координатах кости с учётом её поворотов.",
      en: "Declares a custom Blockbench / GeckoLib 3D entity (`.geo.json` + `.animation.json`) with **zero slot limits** and live `/sc reload` support!\n• **AI Modes (`ai:`)**: `hostile` (melee boss/monster), `passive` (wandering mob), `turret` (stationary sentry auto-targeting monsters), `vehicle` (drivable multi-seat 3D vehicle — car, boat, aircraft, or hovercraft), `none` (3D prop/statue).\n• **Vehicles & Physics (v1.4.4–1.4.5)**: configure `ai: vehicle`, `vehicle_type` (`car` / `boat` / `aircraft` / `hover`), multi-seat layouts via `seats` (`driver`, `passenger`, `shoot`, `bone=...`), and driving physics (`max_speed`, `reverse_speed`, `acceleration`, `braking`, `turn_speed`, `step_height`, `water_float`, `mount_y`). Vehicles drive automatically from driver WASD/Space input with smooth momentum coasting and safe dismount detection — see **`struct-multiseat-vehicle`**.\n• **Auto Spawn Egg (`spawn_egg:`, v1.2.0)**: add `spawn_egg: true` or `spawn_egg: \"#0F172A #38BDF8\"` right inside `define entity` to auto-generate a `<id>_spawn_egg` item with two-layer tinting — no separate `define item` needed!\n• **Emissive Glowmasks (`_glowmask.png`)**: placing `<name>_glowmask.png` next to the texture automatically renders full-bright emissive layers.\n• **Bone & Locator Particles**: `particle_bone: \"core_locator=end_rod\"` (plus `.animation.json` `particle_effects` & `sound_effects` keyframes) emits particles from exact animated 3D bone/locator world positions."
    },
    example: {
      ru: `namespace gecko

define entity cyber_guardian:
	name: "&b&lКибер-Страж"
	ai: hostile
	model: "gecko:cyber_guardian"
	texture: "gecko:textures/entity/cyber_guardian.png"
	animation: "gecko:cyber_guardian"
	idle_animation: "idle"
	walk_animation: "walk"
	attack_animation: "attack"
	health: 120
	damage: 8
	hitbox: 1.3x2.6
	scale: 1.15
	particle_bone: "core_locator=end_rod"

define entity patrol_car:
	name: "&eПатрульный джип"
	ai: vehicle
	vehicle_type: car
	model: "gecko:patrol_car"
	hitbox: 2.2x1.6
	seats: "driver -0.45 0.75 0.5; passenger 0.45 0.75 0.5; gunner 0 1.4 -0.6 shoot"
	max_speed: 0.70
	reverse_speed: 0.25
	acceleration: 0.16
	braking: 0.30
	turn_speed: 4.5
	step_height: 1.1
	water_float: false`,
      en: `namespace gecko

define entity cyber_guardian:
	name: "&b&lCyber Guardian"
	ai: hostile
	model: "gecko:cyber_guardian"
	texture: "gecko:textures/entity/cyber_guardian.png"
	animation: "gecko:cyber_guardian"
	idle_animation: "idle"
	walk_animation: "walk"
	attack_animation: "attack"
	health: 120
	damage: 8
	hitbox: 1.3x2.6
	scale: 1.15
	particle_bone: "core_locator=end_rod"

define entity patrol_car:
	name: "&ePatrol Jeep"
	ai: vehicle
	vehicle_type: car
	model: "gecko:patrol_car"
	hitbox: 2.2x1.6
	seats: "driver -0.45 0.75 0.5; passenger 0.45 0.75 0.5; gunner 0 1.4 -0.6 shoot"
	max_speed: 0.70
	reverse_speed: 0.25
	acceleration: 0.16
	braking: 0.30
	turn_speed: 4.5
	step_height: 1.1
	water_float: false`
    },
    since: "0.9.10", related: ["struct-multiseat-vehicle", "struct-spawn-eggs", "eff-geo-entity", "define-armor", "eff-geo-item-block", "res-auto-ogg-studio"]
  },
  {
    id: "define-armor", category: "structures",
    name: { ru: "3D-броня, 3D-оружие и 3D-блоки (define armor / item / block)", en: "3D Armor, 3D Weapons & 3D Animated Blocks (define armor / item / block)" },
    syntax: [
      "define armor <id>:\n\tslot: helmet|chestplate|leggings|boots\n\tdefense: <N>\n\ttoughness: <N>\n\tmodel: \"<ns:model>\"\n\ttexture: \"<ns:textures/armor/texture.png>\"\n\tanimation: \"<ns:animations>\"\n\tidle_animation: \"idle\"",
      "define item <id>:\n\tmodel: \"<ns:model>\"\n\ttexture: \"<ns:textures/item/texture.png>\"\n\tanimation: \"<ns:animations>\"\n\tidle_animation: \"idle\"\n\tscale: <N>",
      "define block <id>:\n\tfull: false\n\tfacing: horizontal\n\tmodel: \"<ns:model>\"\n\ttexture: \"<ns:textures/block/texture.png>\"\n\tanimation: \"<ns:animations>\"\n\tidle_animation: \"idle\""
    ],
    desc: {
      ru: "Полная поддержка 3D-моделей Blockbench (`.geo.json` + `.animation.json` + `*_glowmask.png`) для брони, предметов и блоков:\n• **`define armor`**: привязывает кости `armorHead`, `armorBody`, `armorRightArm`, `armorLeftArm`, `armorPelvis`, `armorRightLeg`, `armorLeftLeg`, `armorRightBoot`, `armorLeftBoot` напрямую к скелету игрока и фейковых NPC — **100% синхронизация с анимациями `PlayerAnimator`!**\n• **3D `define item`**: рендерит 3D-модель с анимациями от 1-го лица, от 3-го лица, в хотбаре/инвентаре, в рамке и на земле (автоматический `builtin/entity`, ручной JSON в `models/item` не нужен!).\n• **3D `define block`**: создаёт анимированный `BlockEntity` с поддержкой `facing: horizontal`, `light:` и переключением клипов через `play block animation`.",
      en: "Full Blockbench 3D `.geo.json` + `.animation.json` + `*_glowmask.png` support for armor, items, and blocks:\n• **`define armor`**: binds `armorHead`, `armorBody`, `armorRightArm`, `armorLeftArm`, `armorPelvis`, `armorRightLeg`, `armorLeftLeg`, `armorRightBoot`, `armorLeftBoot` directly to player/NPC humanoid bones — **100% synced with `PlayerAnimator` emotes!**\n• **3D `define item`**: renders animated 3D weapons/items in 1st-person, 3rd-person, GUI slots, item frames, and ground drops automatically.\n• **3D `define block`**: creates an animated 3D `BlockEntity` supporting `facing: horizontal`, `light:`, and `play block animation`."
    },
    example: `namespace gecko

define armor exo_helmet:
	name: "&bЭкзо-шлем"
	slot: helmet
	defense: 4
	toughness: 2.0
	model: "gecko:exo_armor"
	texture: "gecko:textures/armor/exo_armor.png"

define item plasma_rifle:
	name: "&bПлазменная винтовка"
	stack: 1
	model: "gecko:plasma_rifle"
	texture: "gecko:textures/item/plasma_rifle.png"
	animation: "gecko:plasma_rifle"
	idle_animation: "idle"`,
    since: "0.9.10", related: ["define-entity", "eff-geo-item-block", "eff-prop-attach"]
  },
  {
    id: "eff-geo-entity", category: "effects",
    name: { ru: "Призыв и анимации 3D-мобов (spawn geo entity / play geo animation)", en: "Spawn & Animate 3D Geo Entities" },
    syntax: [
      "spawn geo entity|boss|turret|prop \"<ns:id>\" at <location|player|X Y Z> [named \"<name>\"] [health <N>] [damage <N>] [scale <N>] [hitbox <W>x<H>] [ai <mode>]",
      "play geo [entity|mob] animation \"<clip>\" on <entity> [once|loop|hold] [speed <N>]",
      "stop geo [entity|mob] animation on <entity>",
      "set geo texture of <entity> to \"<ns:path.png>\"",
      "set geo scale of <entity> to <N>",
      "clear all geo entities",
      "/sc summon <ns:id> [X Y Z]   (admin chat command)"
    ],
    desc: {
      ru: "Призывает 3D-мобов из `define entity` (или напрямую по модели `model \"...\" texture \"...\"`) и управляет их анимациями, текстурой фаз босса и масштабом в реальном времени. Сразу после спавна сущность доступна через `last spawned entity` (а также её можно выводить в 3D прямо внутри GUI через `entity \"gecko:cyber_guardian\"`!).",
      en: "Spawns 3D entities defined via `define entity` (or inline `model`/`texture` overrides) and controls their animations, boss-phase textures, and scale on the fly. Accessible immediately via `last spawned entity` and renderable live inside GUI screens via `entity \"gecko:cyber_guardian\"`."
    },
    example: `command /boss:
	spawn geo entity "gecko:cyber_guardian" at player
	play geo animation "roar" on last spawned entity once speed 1.0`,
    since: "0.9.10", related: ["define-entity", "cmd-summon", "expr-leash", "eff-geo-item-block", "cond-geo-animation", "event-geo-anim"]
  },
  {
    id: "eff-geo-item-block", category: "effects",
    name: { ru: "Анимации 3D-предметов и 3D-блоков (play item / block animation)", en: "Trigger 3D Item & 3D Block Animations" },
    syntax: [
      "play [geo] item animation \"<clip>\" [for <player>] [mainhand|offhand] [first person|third person] [once|loop] [speed <N>]",
      "stop [geo] item animation [for <player>] [mainhand|offhand]",
      "play [geo] block animation \"<clip>\" at <targeted block | event-block | loop-block | X Y Z | location> [once|loop|hold] [speed <N>]",
      "stop [geo] block animation at <targeted block | event-block | loop-block | X Y Z | location>"
    ],
    desc: {
      ru: "Запускает 3D-анимацию (`.animation.json` с поддержкой математических выражений Molang `math.sin(query.anim_time * ...)`) на кастомном 3D-предмете в руке игрока (отдача выстрела, перезарядка, осмотр оружия) или на установленном в мире 3D-блоке (открытие сейфа, активация голограммы).",
      en: "Triggers a `.animation.json` clip (including live Molang math expressions) on a held 3D item (recoil, reload, inspect) or a placed 3D block in the world."
    },
    example: `on right click:
	if player is holding gecko:plasma_rifle:
		play item animation "shoot" for player once speed 1.25
	if "%block%" is "gecko:holo_terminal":
		play block animation "activate" at targeted block once`,
    since: "0.9.10", related: ["define-armor", "eff-geo-entity", "res-auto-ogg-studio", "cond-geo-animation", "event-geo-anim"]
  },
  {
    id: "eff-npc", category: "effects",
    name: { ru: "Фейковые игроки-NPC со скинами и эмоциями (spawn npc)", en: "Fake Player NPCs with Skins & Emotes (spawn npc)" },
    syntax: [
      "spawn npc \"<id>\" at <player|location|X Y Z> [named \"<name>\"] [skin \"<nick | URL | ns:path.png>\"] [wide|slim] [look true|false] [vulnerable] [sneaking]",
      "equip npc \"<id>\" with <mainhand|offhand|helmet|chestplate|leggings|boots> <item>",
      "play npc animation \"<ns:emote>\" on npc \"<id>\" [speed <N>]",
      "stop npc animation on npc \"<id>\"",
      "make npc \"<id>\" look at <player|location|X Y Z>",
      "make npc \"<id>\" walk to <player|location|X Y Z> [speed <N>]",
      "set skin|name of npc \"<id>\" to <value>",
      "remove npc \"<id>\"",
      "clear all npcs"
    ],
    desc: {
      ru: "Создаёт полноценного NPC-человека без засорения таб-листа:\n• **Любые скины**: локальный PNG из `resources/` (`\"gecko:textures/skins/commander.png\"`), прямая ссылка `https://...` или ник лицензионного игрока + модели рук Steve (`wide`) и Alex (`slim`).\n• **Эмоции `PlayerAnimator`**: проигрывает любые анимации из внутриигровой Студии (`play npc animation \"gecko:npc_salute\" on npc \"commander\"`)!\n• **3D-экипировка и аттачи**: NPC носит кастомную 3D-броню (`define armor`), держит 3D-оружие (`define item`) и поддерживает 3D-аттачи к костям (`attach prop ... to body of npc \"id\"`).",
      en: "Spawns a full humanoid player NPC without polluting the server tab list:\n• **Flexible Skins**: local resource PNG (`\"gecko:textures/skins/commander.png\"`), HTTP PNG URL, or player nickname, in `wide` (Steve) or `slim` (Alex) model styles.\n• **`PlayerAnimator` Emotes**: plays any Studio/Emotecraft animation via `play npc animation`.\n• **3D Gear & Props**: wears bone-synced 3D armor, holds 3D weapons, and accepts bone prop attachments."
    },
    example: `command /commander:
	spawn npc "commander" at player named "&b★ Командор Векс" skin "gecko:textures/skins/commander.png" wide look true
	equip npc "commander" with chestplate gecko:exo_chestplate
	equip npc "commander" with mainhand gecko:plasma_rifle
	play npc animation "gecko:npc_salute" on npc "commander"`,
    since: "0.9.10", related: ["event-npc", "eff-prop-attach", "define-armor"]
  },
  {
    id: "event-npc", category: "events",
    name: { ru: "Взаимодействие с фейковым NPC (on npc click / attack)", en: "Fake NPC Interaction Events (on npc click / attack)" },
    syntax: [
      "on npc click [\"<id>\"]:",
      "on npc attack [\"<id>\"]:"
    ],
    desc: {
      ru: "Срабатывает при нажатии ПКМ (`on npc click`) или ударе ЛКМ (`on npc attack`) по фейковому игроку-NPC. Если указать строковый ID (например `on npc click \"commander\":`), обработчик сработает только для этого NPC. Внутри доступны `player` и `%npc%` (ID нажатого NPC).",
      en: "Fires when a player right-clicks (`on npc click`) or hits (`on npc attack`) a fake NPC. Optional string ID filters a specific NPC; `%npc%` holds the NPC's ID."
    },
    example: `on npc click "commander":
	make npc "commander" look at player
	play npc animation "gecko:npc_salute" on npc "commander"
	send "&b[Командор] &fЧесть имею, %player%!" to player`,
    since: "0.9.10", related: ["eff-npc", "eff-open-screen"]
  },
  {
    id: "eff-prop-attach", category: "effects",
    name: { ru: "3D-аттачи (Props), кадрирование костей и Rigged-броня (attach prop)", en: "3D Bone Attachments, Bone Slicing & Rigged Models (attach prop)" },
    syntax: [
      "attach prop \"<slot>\" model \"<ns:model>\" [texture \"<ns:path.png>\"] [glow_texture \"<ns:path.png>\"] [anim_file \"<ns:animations/...animation.json>\"] [animation \"<clip>\"] [anim_speed <N>] [anim_mode auto|loop|once|hold] [glow] [color #AARRGGBB] [bones \"<b1,b2>\"] to <head|body|right_arm|left_arm|right_leg|left_leg> of <player | npc \"id\"> [offset <X> <Y> <Z>] [rotation <RX> <RY> <RZ>] [scale <N>]",
      "attach prop \"<slot>\" model \"<ns:model>\" [texture \"<ns:path.png>\"] [anim_file \"<path>\"] [animation \"<clip>\"] [anim_speed <N>] [anim_mode auto|loop|once|hold] [glow] [color #AARRGGBB] [bones \"<b1,b2>\"] rigged [map \"<geoBone=limb; ...>\"] to <player | npc \"id\"> [offset <X> <Y> <Z>] [rotation <RX> <RY> <RZ>] [scale <N>]",
      "attach prop \"<slot>\" item \"<item_id>\" to <bone> of <player | npc \"id\"> [glow] [offset <X> <Y> <Z>] [rotation <RX> <RY> <RZ>] [scale <N>]",
      "detach prop \"<slot>\" from <player | npc \"id\">",
      "clear props of <player | npc \"id\">"
    ],
    desc: {
      ru: "Прикрепляет 3D-модель `.geo.json` (с собственной анимацией и `_glowmask.png`!) или любой предмет к костям тела игрока или фейкового NPC (`head`, `body`, `right_arm`, `left_arm`, `right_leg`, `left_leg`) с полным повторением ходьбы, приседания и `PlayerAnimator`. Смещения `offset` задаются в пикселях Blockbench (`16 px = 1 блок`).\n• **Анимация, скорость, режим и визуал (v1.5.5):** укажите отдельный путь к файлу анимаций `anim_file \"ns:animations/drone.animation.json\"` (если не указан — ищется по имени модели), клип `animation \"hover\"`, скорость `anim_speed 1.5` (`0..10`), режим воспроизведения `anim_mode auto|loop|once|hold` (или короткие флаги `loop` / `once` / `hold`), полное свечение в темноте `glow`, отдельную маску свечения `glow_texture \"ns:textures/..._glowmask.png\"` и цветовой оттенок `color #FF38BDF8`.\n• **Кадрирование костей (`bones`, v1.4.6):** укажите `bones \"pauldron_r,glove_r\"`, чтобы отобразить только нужные кости из большой `.geo.json` модели.\n• **Риггинг одной модели на все части тела (`rigged` / `to all` + `map`, v1.4.6):** прикрепляет ОДНУ `.geo.json`-модель костюма или брони сразу на все 6 конечностей игрока — плечи и рукава автоматически двигаются с руками, шлем — с головой, поножи — с ногами! Авто-определение костей (`head`/`body`/`shoulder_r`/`left_arm`/`right_leg`…) можно переопределить картой `map \"pauldron_r=right_arm; cape=body; extra=off\"`.\n• **3D Prop Gizmo в Studio (`❖ Редактор → PRP`, v1.4.6–1.5.5):** редактирует строки `attach prop` напрямую с реальным рендером `PlayerPropLayer`, точными 3D-стрелками `Move` / 3D-кольцами `Rotate` / кубиками `Scale`, выбором файла анимации (`anim_file`), клипов из него (`animation`), скорости (`anim_speed`), режима (`anim_mode`), свечения (`glow`, `glow_texture`), цветового пикера (`color`), кнопками `▶/⏸` и `↺` в превью, показом **всех пропов скрипта сразу** (`Все`), тестом ходьбы (`Шаг`), Tab-автодополнением и интерактивной полоской костей (кадрирование и `Auto-Rig`).",
      en: "Attaches an animated `.geo.json` 3D model (with `_glowmask.png` support) or any Minecraft/custom item to player or fake NPC bones (`head`, `body`, `right_arm`, `left_arm`, `right_leg`, `left_leg`), seamlessly following walking, sneaking, and `PlayerAnimator` animations. Offsets use Blockbench pixels (`16 px = 1 block`).\n• **Animation File, Speed, Play Mode & Glow/Tint (v1.5.5):** specify an explicit `.animation.json` file with `anim_file \"ns:animations/drone.animation.json\"` (auto-resolved from `model` if omitted), clip name `animation \"hover\"`, playback speed `anim_speed 1.5` (`0..10`), play mode `anim_mode auto|loop|once|hold` (or shorthand `loop` / `once` / `hold`), fullbright `glow`, custom `glow_texture \"ns:textures/..._glowmask.png\"`, and ARGB tint `color #FF38BDF8`.\n• **Bone Slicing (`bones`, v1.4.6):** pass `bones \"pauldron_r,glove_r\"` to render only specific bones from a `.geo.json` model.\n• **Single-Model Full-Body Rigging (`rigged` / `to all` + `map`, v1.4.6):** attaches ONE `.geo.json` armor/suit model across all 6 player limbs so shoulders and sleeves move with arms, helmets rotate with the head, and greaves follow the legs! Auto-detected bone assignments can be overridden with `map \"pauldron_r=right_arm; cape=body; extra=off\"`.\n• **Studio 3D Prop Gizmo (`❖ Editor → PRP`, v1.4.6–1.5.5):** edits `attach prop` lines directly with live `PlayerPropLayer` rendering, exact 3D `Move` arrows / `Rotate` rings / `Scale` cubes, dedicated `anim_file` & live clip-name autocomplete, `anim_speed`, `anim_mode`, `glow`, `glow_texture`, ARGB `color` picker, `▶/⏸` and `↺` animation preview controls, an **`All`** multi-prop toggle, **`Walk`** cycle preview, and an interactive Bone Slicer / `Auto-Rig` bar."
    },
    example: {
      ru: `# 1. Анимированный 3D-проп с отдельным файлом анимации, скоростью, режимом и свечением (v1.5.5)
command /equip_drone:
	attach prop "drone" model "gecko:shoulder_drone" anim_file "gecko:animations/drone.animation.json" animation "hover" anim_speed 1.4 anim_mode loop glow color #FFE0F2FE to body of player offset -6 5 2 scale 0.85
	attach prop "bag" item "minecraft:bundle" to body of player offset 0 -3 4 rotation 0 180 0 scale 1.1

# 2. Одна модель брони на ВСЕ части тела (плечи двигаются с руками, шлем с головой!)
command /equip_exo:
	attach prop "exo_suit" model "gecko:exo_armor" rigged map "shoulder_r=right_arm; shoulder_l=left_arm; cape=body" to player

# 3. Кадрирование только правого наплечника из общей модели
command /equip_pauldron:
	attach prop "pauldron" model "gecko:exo_armor" bones "shoulder_r,pauldron_spike" to right_arm of player`,
      en: `# 1. Animated 3D prop with explicit animation file, speed, loop mode, glow, and tint (v1.5.5)
command /equip_drone:
	attach prop "drone" model "gecko:shoulder_drone" anim_file "gecko:animations/drone.animation.json" animation "hover" anim_speed 1.4 anim_mode loop glow color #FFE0F2FE to body of player offset -6 5 2 scale 0.85
	attach prop "bag" item "minecraft:bundle" to body of player offset 0 -3 4 rotation 0 180 0 scale 1.1

# 2. Single armor model rigged across ALL 6 player limbs (shoulders swing with arms!)
command /equip_exo:
	attach prop "exo_suit" model "gecko:exo_armor" rigged map "shoulder_r=right_arm; shoulder_l=left_arm; cape=body" to player

# 3. Slice only the right pauldron bones out of a full model
command /equip_pauldron:
	attach prop "pauldron" model "gecko:exo_armor" bones "shoulder_r,pauldron_spike" to right_arm of player`
    },
    since: "0.9.10", related: ["studio-universal-editor", "eff-npc", "define-armor", "eff-geo-entity"]
  },
  {
    id: "eff-camera-cutscene", category: "effects",
    name: { ru: "Катсцены, 3rd-person камера от игрока, поворот, F5 и CCTV (play cutscene)", en: "Cutscenes, Third-Person Player Camera, Scripted Rotation, F5 Lock & CCTV" },
    syntax: [
      "play cutscene for <player> third_person|follow|orbit [<entity|npc \"id\">] [distance <D>] [height <H>] [shoulder <S>] [yaw <Y>] [pitch <P>] [world_yaw|relative_yaw] [no_clip|collide] [looking at <target|loc>] [for <N>s | infinite] [lock|unlock] [freeze_hitbox|free_hitbox] [lock_look|free_look] [lock_f5|allow_f5] [lock_keys|free_keys] [allow_interact]",
      "rotate camera [of|for <player>] to|by yaw <Y> [pitch <P>] [distance <D>] [height <H>] [shoulder <S>] [in <N> seconds|ticks]",
      "rotate camera [of|for <player>] to look at <entity | npc \"id\" | loc | X Y Z> [in <N> seconds|ticks]",
      "set camera orbit [of|for <player>] [yaw <Y>] [pitch <P>] [distance <D>] [height <H>] [shoulder <S>] [world_yaw|relative_yaw] [no_clip|collide] [in <N> seconds|ticks]",
      "set|lock [camera] perspective [of|for <player>] [to first_person|third_person|third_person_back|third_person_front] [locked|unlocked]",
      "unlock|reset [camera] perspective [of|for <player>]",
      "play cutscene for <player> at <loc | X Y Z> [yaw <Y>] [pitch <P>] [for <N>s | infinite] [cctv|load_chunks|no_load_chunks] [view_distance <2..8>] [looking at <target | npc \"id\" | X Y Z>] [lock_f5|allow_f5] [lock_keys [strict]|lock_all_keys|free_keys] [lock|unlock] [freeze_hitbox|free_hitbox] [lock_look|free_look] [allow_interact] [hide_hand|show_hand]",
      "play cutscene for <player> points \"<X1 Y1 Z1; X2 Y2 Z2...>\" | <{loc}> [for <N> seconds|ticks | infinite] [cctv] [view_distance <2..8>] [looking at ...] [lock_f5|allow_f5] [lock_keys|lock_all_keys|free_keys] [lock|unlock] [freeze_hitbox|free_hitbox] [lock_look|free_look] [hide_hand|show_hand]",
      "move camera of <player> from <loc1> to <loc2> in <N> seconds|ticks [cctv] [view_distance <2..8>] [looking at <target>] [lock_f5|allow_f5] [lock_keys|lock_all_keys|free_keys] [lock|unlock] [freeze_hitbox|free_hitbox] [lock_look|free_look] [hide_hand|show_hand]",
      "stop cutscene [of|for <player>]"
    ],
    desc: {
      ru: "Кинематографичный пролёт камеры по гладкому сплайну **Catmull-Rom** (240+ FPS), **закреплённая 3rd-person / орбитальная камера от игрока** со скриптовым поворотом и блокировкой F5 (**v1.5.7**), а также **удалённые CCTV-камеры** в дальних чанках (**v1.5.5**):\n• **Закреплённая камера от 3-го лица / орбиты вокруг игрока (v1.5.7):**\n  – `third_person` / `follow [<entity|npc \"id\">]` — привязывает камеру к игроку (или сущности/NPC) и двигается за ним в 240+ FPS с защитой от проваливания в стены (`collide` по умолчанию, отключается через `no_clip`). `yaw` по умолчанию относителен взгляда игрока (`relative_yaw`: `0` = вид со спины, `180` = вид спереди в лицо, `90` = сбоку); `distance` (по умолчанию `3.5`), `height` (`1.65`), `shoulder` (`+` правое плечо, `-` левое).\n  – `orbit [<entity|npc \"id\">]` (или флаг `world_yaw` / `fixed_yaw`) — фиксирует мировой угол камеры (не зависит от поворота тела игрока, пока скрипт сам не повернёт камеру).\n  – Работает бессрочно (`infinite`) до `stop cutscene`, если не указан `for <время>`. С `unlock free_look` игрок может свободно ходить и вертеть камерой, не имея возможности переключить F5; с `lock lock_look` (по умолчанию) угол жёстко контролируется скриптом.\n• **Плавный скриптовый поворот камеры в любой момент (v1.5.7):**\n  – `rotate camera of player to yaw 180 pitch 10 [distance 4.5] [in 1.2 seconds]` — плавно (smoothstep 240+ FPS) поворачивает активную камеру (или взгляд игрока, если катсцена не активна) к нужным углам без перезапуска и рывков.\n  – `rotate camera of player by yaw 90 pitch 0 in 1 second` — плавно докручивает камеру на относительный угол (например `by yaw 360 in 3 seconds` делает полный облёт вокруг игрока).\n  – `rotate camera of player to look at npc \"boss\" in 1 second` — наводит камеру на цель.\n  – `set camera orbit of player ...` — меняет `yaw`, `pitch`, `distance`, `height`, `shoulder`, `world_yaw`/`relative_yaw`, `no_clip`/`collide` на лету (сохраняя активный `looking at`).\n• **Блокировка F5 и управление перспективой (v1.5.7):**\n  – В катсценах переключение **F5** заблокировано по умолчанию (`lock_f5` / `lock_perspective`, отключить — `allow_f5` / `free_f5`), а исходная перспектива игрока восстанавливается после `stop cutscene`.\n  – Вне катсцен доступны автономные команды: `lock perspective of player [to first_person|third_person|third_person_front]`, `set perspective of player to third_person locked`, `unlock perspective of player` и `reset perspective of player` (полностью блокируют F5 без блокировки остальных клавиш).\n• **Удалённые CCTV-камеры с прогрузкой чанков, мобов и 3D-звуков (v1.5.5):** если камера дальше 20 блоков (или указан `cctv` / `load_chunks`), сервер стримит чанки (`view_distance <2..8>`, по умолчанию `5`), сущности и 3D-звуки с точки камеры; по `stop cutscene` чанки мгновенно возвращаются.\n• **Клавиатура, движение, неподвижный хитбокс, клики и рука:** `free_keys` (по умолчанию), `lock_keys` (блокирует ванильные клавиши, оставляя `on key` скрипта), `lock_all_keys` (блокирует всё, кроме ESC); `lock`/`unlock`, `freeze_hitbox` (алиасы `fixed_hitbox`, `static_hitbox`, `lock_hitbox`, `immovable`, `freeze_body` — v1.5.8: жёстко фиксирует хитбокс игрока на месте на сервере и клиенте, защищая от гравитации, воды и толчков; выключить — `free_hitbox`), `lock_look`/`free_look`, `hide_hand`/`show_hand`, `allow_interact`, `free`.",
      en: "Cinematic per-frame **Catmull-Rom spline** camera flight (240+ FPS), **pinned third-person / orbit player cameras** with on-demand scripted rotation and F5 lock (**v1.5.7**), and full **remote CCTV security cameras** in distant chunks (**v1.5.5**):\n• **Pinned Third-Person & Orbit Player Camera (v1.5.7):**\n  – `third_person` / `follow [<entity|npc \"id\">]` — attaches the camera to the player (or any entity/NPC) at 240+ FPS with automatic wall-clip prevention (`collide` by default, disable with `no_clip`). `yaw` defaults to player-relative (`relative_yaw`: `0` = behind back, `180` = facing front, `90` = side profile); configure `distance` (default `3.5`), `height` (`1.65`), and `shoulder` (`+` right, `-` left).\n  – `orbit [<entity|npc \"id\">]` (or `world_yaw` / `fixed_yaw`) — locks the camera to an exact world azimuth regardless of player facing until rotated by script.\n  – Stays active (`infinite`) until `stop cutscene` unless `for <duration>` is set. Combine with `unlock free_look` for F5-locked third-person gameplay, or keep default `lock lock_look` for full scripted camera control.\n• **Smooth On-Demand Scripted Camera Rotation (v1.5.7):**\n  – `rotate camera of player to yaw 180 pitch 10 [distance 4.5] [in 1.2 seconds]` — smoothly (240+ FPS smoothstep) rotates the active camera (or the player's own view outside a cutscene) without restarting or snapping.\n  – `rotate camera of player by yaw 90 pitch 0 in 1 second` — adds a relative angle delta (e.g. `by yaw 360 in 3 seconds` performs a full 360 orbit around the player).\n  – `rotate camera of player to look at npc \"boss\" in 1 second` — aims the camera at a live entity, NPC, or location.\n  – `set camera orbit of player ...` — smoothly adjusts `yaw`, `pitch`, `distance`, `height`, `shoulder`, `world_yaw`/`relative_yaw`, or `no_clip`/`collide` on the fly while preserving an active `looking at` target.\n• **F5 Perspective Locking (v1.5.7):**\n  – During cutscenes, **F5** perspective toggling is blocked by default (`lock_f5` / `lock_perspective`; opt out with `allow_f5` / `free_f5`) and the player's original perspective is restored on `stop cutscene`.\n  – Outside cutscenes, use standalone commands: `lock perspective of player [to first_person|third_person|third_person_front]`, `set perspective of player to third_person locked`, `unlock perspective of player`, and `reset perspective of player` (blocks F5 without locking other keys).\n• **Remote CCTV Chunk, Entity & 3D Audio Streaming (v1.5.5):** cameras >20 blocks away (or marked `cctv` / `load_chunks`) stream live chunks (`view_distance <2..8>`, default `5`), entities, and 3D audio from the camera and restore chunks on `stop cutscene`.\n• **Keyboard, Movement, Frozen Hitbox, Interaction & Hand Controls:** `free_keys` (default), `lock_keys` (blocks vanilla keys while keeping script `on key`), `lock_all_keys` (blocks all keys except ESC); `lock`/`unlock`, `freeze_hitbox` (aliases `fixed_hitbox`, `static_hitbox`, `lock_hitbox`, `immovable`, `freeze_body` — v1.5.8: pins the player's hitbox and body in place on both server and client against gravity, water, knockback, and pushing; opt out with `free_hitbox`), `lock_look`/`free_look`, `hide_hand`/`show_hand`, `allow_interact`, `free`."
    },
    example: {
      ru: `# 1. Закрепить 3rd-person камеру на игроке (F5 заблокирован!) и плавно развернуть скриптом
command /cam3p:
	play cutscene for player third_person distance 3.8 height 1.7 shoulder 0.5 yaw 0 pitch 12 unlock lock_look lock_f5
	wait 2 seconds
	# Плавно облетаем камеру спереди (в лицо игроку) за 1.2 секунды:
	rotate camera of player to yaw 180 pitch 6 distance 2.8 in 1.2 seconds
	wait 2 seconds
	# Возвращаем за спину и плавно выходим:
	rotate camera of player to yaw 0 pitch 12 distance 3.8 in 1 second
	wait 1.2 seconds
	stop cutscene of player

# 2. Автономная блокировка ванильного F5 без катсцены
command /force_fp:
	lock perspective of player to first_person

command /free_f5:
	unlock perspective of player

# 3. Удалённая CCTV-камера в дальних чанках (выход по X)
command /cctv <text>:
	if {cctv::%arg-1%} is not set:
		reply "&cКамера не найдена!"
		stop
	set {-in_cctv::%player%} to true
	play cutscene for player at {cctv::%arg-1%} cctv view_distance 5 lock_keys free_look

on key X:
	if {-in_cctv::%player%} is true:
		delete {-in_cctv::%player%}
		stop cutscene of player`,
      en: `# 1. Pin a third-person camera to the player (F5 locked!) and rotate it smoothly via script
command /cam3p:
	play cutscene for player third_person distance 3.8 height 1.7 shoulder 0.5 yaw 0 pitch 12 unlock lock_look lock_f5
	wait 2 seconds
	# Smoothly swing the camera around to face the player over 1.2 seconds:
	rotate camera of player to yaw 180 pitch 6 distance 2.8 in 1.2 seconds
	wait 2 seconds
	# Swing back behind the player and exit:
	rotate camera of player to yaw 0 pitch 12 distance 3.8 in 1 second
	wait 1.2 seconds
	stop cutscene of player

# 2. Standalone vanilla F5 perspective lock without a cutscene
command /force_fp:
	lock perspective of player to first_person

command /free_f5:
	unlock perspective of player

# 3. Remote CCTV camera in distant chunks (press X to exit)
command /cctv <text>:
	if {cctv::%arg-1%} is not set:
		reply "&cCamera not found!"
		stop
	set {-in_cctv::%player%} to true
	play cutscene for player at {cctv::%arg-1%} cctv view_distance 5 lock_keys free_look

on key X:
	if {-in_cctv::%player%} is true:
		delete {-in_cctv::%player%}
		stop cutscene of player`
    },
    since: "0.9.10", related: ["eff-camera", "eff-npc", "eff-geo-entity", "event-key"]
  },
  {
    id: "res-auto-ogg-studio", category: "config",
    name: { ru: "Авто-регистрация звуков .ogg + 3D-вьюер и аудиоплеер в Студии", en: "Auto .ogg Sound Registration + Studio 3D Geo Viewer & Audio Player" },
    syntax: [
      "scriptcraft/resources/assets/<ns>/sounds/<name>.ogg -> play sound <ns>:<name> to player",
      "scriptcraft/resources/assets/<ns>/geo/<model>.geo.json"
    ],
    desc: {
      ru: "Удобная работа со звуками и 3D-моделями прямо внутри игры:\n• **Никакого окна «Установить серверный ресурспак: Да / Нет?» (`disableVanillaResourcePackPrompt = true`)**: ресурсы из `scriptcraft/resources/assets` передаются через собственный кэш мода (`scriptcraft/cache/assets`), 3D-модели `.geo.json`/`.animation.json` и текстуры мобов/брони подхватываются на лету вообще без перезагрузки ресурспаков, а лишний ванильный запрос из `server.properties` автоматически подавляется.\n• **Авто-звуки `.ogg` без ручного `sounds.json`**: достаточно положить любой `.ogg` файл в `scriptcraft/resources/assets/<ns>/sounds/` (например `assets/gecko/sounds/plasma_shot.ogg`) и выполнить `/sc reload resources` — ScriptCraft автоматически сгенерирует и объединит `sounds.json`, синхронизирует звук клиентам и позволит сразу вызывать `play sound gecko:plasma_shot`! Подпапки переводятся в точки или слэши (`sounds/ui/click.ogg` → `ns:ui.click` или `ns:ui/click`).\n• **Встроенный OGG-аудиоплеер в Студии**: при открытии `.ogg` в Проводнике Студии отображается реальная звуковая волна (Waveform), кнопки Play/Pause/Stop/Loop, перемотка, ползунки Volume/Pitch и кнопка `→ В скрипт`, вставляющая готовую команду `play sound ...`!\n• **Интерактивный 3D-превьюер `.geo.json` в Студии**: открывает любую модель Blockbench прямо в редакторе с вращением ЛКМ, панорамированием ПКМ, зумом колёсиком, проверкой всех клипов `.animation.json`, подсветкой `_glowmask.png`, списком костей/локаторов и генератором заготовок `+ Entity / + Item / + Armor / + Block`!",
      en: "Zero-boilerplate `.ogg` audio and interactive 3D model tooling inside Studio:\n• **Automatic `.ogg` Sound Registration**: drop any `.ogg` file into `scriptcraft/resources/assets/<ns>/sounds/` and run `/sc reload resources` — ScriptCraft auto-generates/merges `sounds.json` and syncs it to clients with no manual JSON needed.\n• **Studio OGG Audio Player**: inspect real PCM waveforms, scrub, loop, test volume/pitch, and click `→ Insert` to paste a ready `play sound` line.\n• **Studio 3D `.geo.json` Viewer**: orbit, pan, and zoom Blockbench models live inside Studio, preview `.animation.json` clips & `_glowmask.png` layers, inspect bones/locators, and generate `define` snippets in one click."
    },
    example: `# Положите файл scriptcraft/resources/assets/gecko/sounds/plasma_shot.ogg
# Никакой sounds.json создавать НЕ нужно! Сразу пишите в скрипте:
on right click:
	if player is holding gecko:plasma_rifle:
		play sound gecko:plasma_shot at player with volume 0.9 pitch 1.05`,
    since: "0.9.10", related: ["define-entity", "define-armor", "eff-geo-item-block"]
  }
,
  {
    id: "cfg-dynamic-real-ids", category: "config",
    name: {
      ru: "Настоящие modid:item / modid:block через Mixin + Виджет загрузки сверху слева",
      en: "Mixin Dynamic Real IDs (modid:item / modid:block) + Top-Left Download Progress Toast"
    },
    syntax: [
      "useLegacySlotPool = false"
    ],
    desc: {
      ru: "Полный отказ от ручного кэша слотов и перезапусков игры за счёт встроенного **Mixin-движка динамической регистрации** и фоновой синхронизации кэша:\n• **Вход с 1-й попытки с настоящими `modid:item` / `modid:block`**: при подключении сервер передаёт описания `define block / item / armor` и пачки ресурсов в `scriptcraft/cache/assets/`, а клиент через Mixin на лету регистрирует настоящие объекты (`gecko:plasma_rifle`, `gecko:holo_terminal` и т.д.) перед сверкой реестров Forge. Все ID сразу настоящие в F3, `/give`, датапаках, рецептах и JEI!\n• **Горячая регистрация новых ID по `/sc reload` (Вариант Б)**: новые `define block` / `define item` на работающем сервере сразу регистрируются у всех онлайн-игроков (`HotRegistryPacket`) без кика и без рестарта!\n• **Компактная плашка прогресса слева сверху (в стиле уведомлений скриптов)**: ванильные и модовые меню входа и загрузки мира остаются нетронутыми — поверх них в левом верхнем углу выводится аккуратный прогресс-бар с **процентом (`0%..100%`)**, **именем текущего скачиваемого файла** и **счётчиком оставшихся файлов (`Осталось файлов: X из Y`)**, который не исчезает, пока абсолютно все файлы не скачаются и не применятся.",
      en: "Eliminates slot-cache restarts via **Mixin dynamic registry injection** and seamless asset sync:\n• **First-try server join with real `modid:item` / `modid:block` IDs**: during the login handshake, the server streams `define` metadata and asset batches into `scriptcraft/cache/assets/`, while the client dynamically injects real `Block`/`Item` entries prior to Forge's `injectSnapshot`.\n• **Hot `/sc reload` Registration (Variant B)**: adding brand-new `define block` or `define item` IDs on a live server immediately registers them on the server and all connected clients (`HotRegistryPacket`).\n• **Compact Top-Left Download Progress Widget**: leaves vanilla/modded connection and world-loading screens completely untouched, displaying a sleek script-toast-style widget in the top-left corner with **percentage (`0%..100%`)**, **currently downloading file**, and **remaining file count** that stays pinned until every file finishes downloading."
    },
    example: `[general]
# false (по умолчанию): настоящие modid:item / modid:block без рестарта клиента и авто-миграция старых слотов!
useLegacySlotPool = false

[resources]
syncResourcesToClients = true
disableVanillaResourcePackPrompt = true`,
    since: "0.9.15", related: ["define-entity", "define-armor", "res-auto-ogg-studio"]
  },
  {
    id: "hud-animate-tween", category: "hud",
    name: {
      ru: "Плавные Tween-анимации элементов и групп HUD (animate hud)",
      en: "Smooth HUD Element & Group Tween Animations (animate hud)"
    },
    syntax: [
      "animate hud \"<id>\" [for <target>] [to <X> <Y>] [alpha <0..1>] [scale <S>] [rotate <deg>] [in <N> ticks|seconds] [linear|ease_out|ease_in|ease_in_out|bounce]",
      "animate hud group \"<group>\" [for <target>] [to <dX> <dY>] [alpha <0..1>] [scale <S>] [in <N> ticks|seconds] [easing]"
    ],
    desc: {
      ru: "Плавная клиентская интерполяция (60–240+ FPS без спама пакетами!) координат `X/Y`, прозрачности `alpha`, масштаба `scale` и угла `rotate` как для отдельного элемента HUD по `id`, так и для целой карточки-группы (`animate hud group \"quest\"`). Поддерживаются кривые `ease_out` (по умолчанию), `linear`, `ease_in`, `ease_in_out` и пружинящая `bounce`.",
      en: "Client-side 60–240+ FPS tweening of `X/Y` position, `alpha` opacity, `scale`, and `rotate` angle for individual HUD elements or entire HUD groups (`animate hud group`), with `ease_out`, `linear`, `ease_in`, `ease_in_out`, and `bounce` curves."
    },
    example: `animate hud group "quest_popup" for player to 0 18 alpha 1.0 scale 1.0 in 12 ticks bounce
wait 3 seconds
animate hud group "quest_popup" for player to 0 -60 alpha 0.0 in 10 ticks ease_in`,
    since: "1.1.0", related: ["hud-create", "screen-animate", "hud-show-hide"]
  },
  {
    id: "hud-waypoints", category: "hud",
    name: {
      ru: "3D-маркеры мира на экране (World-to-Screen Waypoints, шрифты, строки, лучи, сохранение)",
      en: "3D World-to-Screen Waypoints (Custom Icons, Fonts, Multiline, Beams & Persistence)"
    },
    syntax: [
      "set waypoint \"<id>\" [for <target>] at <X Y Z | target | location ~~vector(...)> [text \"<line 1\\nline 2>\"] [line \"<extra line>\" ...] [icon \"<item | ns:path.png | diamond | pin | star | flag | exclamation | skull | none>\"] [icon_size <W>x<H>] [icon_color #HEX]",
      "set waypoint ... [font \"<font_id>\"] [font_size <6..48>] [scale <0.25..4.0>] [line_spacing <N>] [align left|center|right] [shadow | no_shadow] [show_distance | no_distance] [distance_text \"&7%distance% m\"]",
      "set waypoint ... [color #HEX] [bg #AARRGGBB | none] [border #AARRGGBB] [radius <0..16>] [pad <0..16>] [offset <X> <Y>]",
      "set waypoint ... [min_distance <N>] [max_distance <N>] [fade_distance <N>] [near_fade <N>] [distance_scale] [anim bob|float|pulse|bounce|heartbeat|spin|shake|glow|neon_border|shimmer|scanline|none] [text_anim typewriter|typewriter_cursor|decode|wave|rainbow|glitch|flicker|fade_chars|none] [anim_speed <0.1..5.0>] [anim_strength <0.1..3.0>] [no_text_anim_loop] [beam [beam_color #HEX] | no_beam] [clamp_edge | no_clamp] [persistent]",
      "remove waypoint \"<id>\" [for <target>]   |   clear waypoints [for <target>]"
    ],
    desc: {
      ru: "Проецирует 3D-координаты мира прямо на 2D HUD игрока с учётом матрицы камеры, FOV и наклона (**расширено в v1.3.8**):\n• **Иконка и разрешение:** предмет (`compass`), любая PNG-текстура (`ns:textures/...png`) с произвольным размером `icon_size WxH` (например `24x24` или `32x16`) и оттенком `icon_color`, встроенные векторные маркеры (`diamond`, `pin`, `star`, `flag`, `exclamation`, `skull`) или `icon \"none\"` (только текст).\n• **Многострочный текст и шрифты:** несколько строк через `\\n` в `text` и/или через повторяющиеся `line \"...\"` / `subtext \"...\"`; кастомные `.ttf`/`.otf` шрифты (`font`), размер (`font_size`), масштаб (`scale`), межстрочный интервал (`line_spacing`), выравнивание (`align left|center|right`), тень (`shadow`/`no_shadow`), HEX/RGB цвета и плейсхолдеры `%distance%`, `%distance_int%`, `%x%`, `%y%`, `%z%` (+ `show_distance` для авто-строки дистанции).\n• **NanoVG-плашка, дистанция, анимации и 3D-луч (обновлено в v1.4.2):** скруглённый фон (`bg #AARRGGBB` или `bg none`), рамка (`border`), `radius`, `pad`, `offset X Y`; границы видимости `min_distance` / `max_distance`, плавное затухание у краёв `fade_distance` и **отдельный радиус затемнения при подходе `near_fade <N>`** (плавно гасит метку при приближении даже при `min_distance 0`), кастомный формат строки дистанции `distance_text \"&7%distance% м\"` (либо `%distance%` / выражения прямо в `text`/`line`), `distance_scale`, **расширенные анимации маркера** `anim bob|float|pulse|bounce|heartbeat|spin|shake|glow|neon_border|shimmer|scanline`, **анимации текста** `text_anim typewriter|typewriter_cursor|decode|wave|rainbow|glitch|flicker|fade_chars`, настройка скорости/силы (`anim_speed`, `anim_strength`, `no_text_anim_loop`), направленная стрелка при `clamp_edge` и опциональный 3D световой столб `beam` / `no_beam` с отдельным цветом **`beam_color #HEX`**.\n• **Сохранение после перезахода (`persistent` / `save`):** опциональный флаг сохраняет вейпоинты игрока на диск (`scriptcraft/variables/waypoints.json`), переживая перезаход на сервер, `/sc reload` и рестарт сервера, пока их не удалят через `remove waypoint` / `clear waypoints`.",
      en: "Projects 3D world coordinates onto the player's 2D HUD using live camera matrices (**expanded in v1.3.8**):\n• **Custom Icons & Resolution:** Minecraft/mod items (`compass`), any PNG texture (`ns:textures/...png`) with arbitrary `icon_size WxH` (e.g. `24x24` or `32x16`) and tint (`icon_color`), built-in vector markers (`diamond`, `pin`, `star`, `flag`, `exclamation`, `skull`), or `icon \"none\"` (text-only).\n• **Multiline Text & Custom Fonts:** multiline labels via `\\n` in `text` and/or repeated `line \"...\"` / `subtext \"...\"`; custom `.ttf`/`.otf` fonts (`font`), `font_size`, `scale`, `line_spacing`, `align left|center|right`, `shadow`/`no_shadow`, HEX/RGB tags, and `%distance%`, `%distance_int%`, `%x%`, `%y%`, `%z%` placeholders (+ `show_distance`).\n• **NanoVG Backdrop, Visibility, Approach Dimming, Expanded Animations & 3D Beam (updated in v1.4.2):** rounded panel (`bg #AARRGGBB` or `bg none`), `border`, `radius`, `pad`, `offset X Y`; visibility range `min_distance` / `max_distance`, edge `fade_distance` plus dedicated **approach dimming radius `near_fade <N>`** (smoothly fades out as you approach even when `min_distance` is 0), custom `distance_text \"&7%distance% m\"` (or `%distance%` / expressions directly in `text`/`line`), `distance_scale`, **expanded marker animations** (`anim bob|float|pulse|bounce|heartbeat|spin|shake|glow|neon_border|shimmer|scanline`), **text animations** (`text_anim typewriter|typewriter_cursor|decode|wave|rainbow|glitch|flicker|fade_chars`), speed/strength controls (`anim_speed`, `anim_strength`, `no_text_anim_loop`), directional off-screen arrow with `clamp_edge`, and toggleable 3D light pillar (`beam` / `no_beam`) with optional custom **`beam_color #HEX`**.\n• **Optional Persistence on Rejoin (`persistent` / `save`):** saves per-player waypoints to disk (`scriptcraft/variables/waypoints.json`) so they survive disconnect/rejoin, `/sc reload`, and server restarts until cleared with `remove waypoint` / `clear waypoints`."
    },
    example: {
      ru: `# Многострочный квестовый маркер с PNG-иконкой 24x24, шрифтом, 3D-лучом и сохранением после перезахода
set waypoint "hq_alpha" for player at player ~~vector(25, 2, 0) text "&e&lШтаб Альфа" line "&7Дистанция: &b%distance% м" line "&aНажмите [F] у терминала" icon "pin" icon_size 20x20 font_size 11 scale 1.0 color #FACC15 bg #CC0B1120 border #FF38BDF8 radius 5 pad 4 min_distance 2 max_distance 250 fade_distance 15 anim bob beam clamp_edge persistent`,
      en: `# Multiline quest waypoint with custom 20x20 icon, font size, 3D beam, and persistence across rejoin
set waypoint "hq_alpha" for player at player ~~vector(25, 2, 0) text "&e&lAlpha HQ" line "&7Distance: &b%distance% m" line "&aPress [F] at terminal" icon "pin" icon_size 20x20 font_size 11 scale 1.0 color #FACC15 bg #CC0B1120 border #FF38BDF8 radius 5 pad 4 min_distance 2 max_distance 250 fade_distance 15 anim bob beam clamp_edge persistent`
    },
    since: "1.3.8", related: ["hud-create", "hud-animate-tween", "cond-waypoint-radius", "expr-waypoint-query"]
  },
  {
    id: "hud-radial-smooth-trail", category: "hud",
    name: {
      ru: "Круговые/кольцевые бары (radial / ring), плавность (smooth), шлейф урона (trail) и бегущая строка (marquee)",
      en: "Radial / Ring Bars, Smooth Interpolation, Damage Trail & Marquee Text"
    },
    syntax: [
      "bar \"<id>\" value <V> max <M> direction <radial | ring> size <WxH> color <#HEX> [smooth] [trail]",
      "bar \"<id>\" value health max max_health size 140x10 color #EF4444 smooth trail",
      "text \"<scrolling text>\" at <X> <Y> size <WxH> marquee [speed_px_sec]"
    ],
    desc: {
      ru: "Новые режимы отображения для полос и текста в HUD и GUI:\n• `direction radial` (круговой сектор перезарядки скилла) и `direction ring` (кольцевой индикатор стамины/заряда вокруг прицела или иконки).\n• `smooth` — плавная покадровая доводка значения полосы на клиенте.\n• `trail` (`damage_trail`) — RPG-шлейф отнятого здоровья/энергии, который на долю секунды задерживается и плавно догоняет основную полосу.\n• `marquee [скорость]` на `text` — плавная бегущая строка с обрезкой по области `size WxH`.",
      en: "Advanced bar and text modes for both HUDs and GUI screens:\n• `direction radial` (pie cooldown) and `direction ring` (circular ring gauge).\n• `smooth` client-side value interpolation and `trail` (`damage_trail`) RPG lag bar when values drop.\n• `marquee [speed]` on `text` for scissor-clipped scrolling ticker banners."
    },
    example: `create hud "combat_bars" for player:
	bar "hp" value health max max_health at 12 -28 size 140x10 anchor bottom_left color #EF4444 smooth trail text "&f❤ %value%/%max%" shadow
	bar "cd_ring" value cooldown max 100 direction ring at 0 0 size 26x26 anchor center color #38BDF8 background #440F172A smooth`,
    since: "1.1.0", related: ["hud-bar", "hud-bar-sources", "screen-text"]
  },
  {
    id: "hud-overlays-combat", category: "hud",
    name: {
      ru: "Полноэкранные эффекты и шутерные оверлеи (vignette, flash, shake, crosshair, hitmarker, damage indicator)",
      en: "Fullscreen & Shooter Overlays (vignette, flash, shake, crosshair, hitmarker, damage indicator)"
    },
    syntax: [
      "vignette [for <target>] color <#AARRGGBB> [intensity <0..2>] [pulse <Hz>]   |   clear vignette [for <target>]",
      "flash screen [for <target>] [color <#AARRGGBB>] [in <N> ticks|seconds]",
      "shake hud [for <target>] [intensity <px>] [in|for <N> ticks|seconds]",
      "set crosshair [for <target>] [style <cross|dot|circle|tactical>] [color <#HEX>] [size <px>] [gap <px>] [dynamic|static]   |   reset crosshair [for <target>]",
      "show hitmarker [for <target>] [color <#HEX>] [crit] [in <N> ticks]",
      "show damage indicator [for <target>] from <attacker | location> [color <#HEX>] [in <N> ticks]"
    ],
    desc: {
      ru: "Встроенный набор боевых и атмосферных экранных эффектов:\n• **Виньетка (`vignette`)**: мягкое затемнение/окрашивание краёв экрана (кровь при низком HP, мороз, радиация) с опциональной пульсацией `pulse`.\n• **Вспышка (`flash screen`)** и **Тряска HUD (`shake hud`)**: мгновенная световая вспышка и затухающая отдача всего интерфейса при взрывах и попаданиях.\n• **Динамический прицел (`set crosshair`)**: автоматически скрывает ванильный крестик и расширяется при беге, прыжке и ударе (`dynamic`).\n• **Хитмаркер (`show hitmarker`)** и **Индикатор направления урона (`show damage indicator`)**: анимированный крестик попадания (двойной при `crit`) и направленная дуга вокруг центра экрана, указывающая на атаковавшего.",
      en: "Built-in combat and atmospheric screen overlays:\n• **Vignette (`vignette`)** with smooth edge gradients and optional sine `pulse`.\n• **Screen Flash (`flash screen`)** and damped **HUD Trauma Shake (`shake hud`)**.\n• **Dynamic Crosshair (`set crosshair`)** (`cross`, `dot`, `circle`, `tactical`) with automatic movement/jump/attack spread.\n• **Animated Hitmarker (`show hitmarker [crit]`)** and **Directional Damage Arc (`show damage indicator from attacker`)**."
    },
    example: `on damage of player:
	shake hud for victim intensity 5 in 10 ticks
	vignette for victim color #AAEF4444 intensity 1.0 pulse 2.0
	if attacker is set:
		show damage indicator for victim from attacker in 20 ticks
		show hitmarker for attacker crit in 8 ticks`,
    since: "1.1.0", related: ["hud-create", "hud-vanilla", "hud-radial-smooth-trail"]
  },
  {
    id: "hud-reactive-sources", category: "hud",
    name: {
      ru: "Реактивные клиентские плейсхолдеры и источники без пакетов (%fps%, %ping%, %speed%, %compass_dir%, %time_hhmm%)",
      en: "Zero-Packet Reactive Client Sources & Placeholders (%fps%, %ping%, %speed%, %compass_dir%, %time_hhmm%)"
    },
    syntax: [
      "bar value <health|max_health|absorption|food|saturation|armor|air|max_air|xp|level|fps|ping|speed|compass_yaw|pitch|cooldown|durability|max_durability|client_x|client_y|client_z|client_download_percent|client_reload_percent|client_loading_percent>",
      "%fps% | %ping% | %speed% | %biome% | %time_hhmm% | %compass_dir% | %held_item% | %durability% | %client_download_percent% | %client_reload_percent% | %client_loading_percent%"
    ],
    desc: {
      ru: "Клиент сам вычисляет эти значения на каждом кадре рендера без единого сетевого пакета от сервера! Можно выводить живой FPS, пинг, скорость движения в блоках/сек (`%speed%`), направление компаса (`%compass_dir%` / `%compass_yaw%`), игровые часы `%time_hhmm%`, биом `%biome%`, прочность предмета `%durability%`, процент перезарядки предмета в руке `cooldown`, а также (v1.3.9) живой прогресс скачивания и перезагрузки ресурсов (`client_download_percent`, `client_reload_percent`, `client_loading_percent`, `client_downloaded_files`, `client_remaining_files`, `client_total_files`, `client_download_file_name`) — в паре с `layer >= 100` и `box fullscreen` они позволяют рисовать собственные экраны загрузки прямо поверх красного экрана перезагрузки Mojang!",
      en: "Evaluated directly on the client every render frame with zero network packets: live `%fps%`, `%ping%`, horizontal `%speed%` (blocks/s), `%compass_dir%` / `%compass_yaw%`, 24h world clock `%time_hhmm%`, `%biome%`, held item `%durability%`, item `%cooldown%`, and (v1.3.9) live asset download & Minecraft resource reload progress (`client_download_percent`, `client_reload_percent`, `client_loading_percent`, `client_downloaded_files`, `client_remaining_files`, `client_total_files`, `client_download_file_name`) — pair with `layer >= 100` and `box fullscreen` to render custom loading screens directly above Mojang's reload screen!"
    },
    example: `create hud "telemetry" for player:
	text "&b%fps% FPS &8| &a%ping% ms &8| &e%compass_dir% &8| &f%time_hhmm% &7(%biome%)" at 8 8 anchor top_left shadow`,
    since: "1.1.0", related: ["hud-bar-sources", "hud-create", "hud-radial-smooth-trail"]
  },
  {
    id: "screen-uniform-style", category: "screen",
    name: {
      ru: "Единая стилизация контролов, + HUD в GUI-редакторе, глобальный ~~vector(...) и автодополнение ресурсов",
      en: "Uniform Control Styling, Studio + HUD Builder, Global ~~vector(...) & Resource Autocomplete"
    },
    syntax: [
      "button | input | slider | toggle ... [bg #AARRGGBB] [gradient #AARRGGBB [horizontal]] [border #AARRGGBB] [border_width N] [radius N] [shadow] [blur]",
      "player \"%player%\" at 0 20 size 70x100 anim \"ns:wave\" walk",
      "<target | location | npc \"id\"> ~~vector(dx, dy, dz)"
    ],
    desc: {
      ru: "Обновления визуального конструктора Студии и языка в **v1.1.0**:\n• **Единый стиль как у `box`**: кнопки `button`, поля ввода `input`, ползунки `slider`, переключатели `toggle` и списки `list` поддерживают кастомный фон `bg`, градиент `gradient`, скругление `radius`, рамку `border` + `border_width`, `shadow` и `blur` (в коде и в Инспекторе GUI-редактора).\n• **Создание HUD прямо в GUI-редакторе**: кнопка `+ HUD` на верхней панели и переключатель `GUI Screen / HUD Overlay` в Палитре. Названия экранов `open screen \"id\"` больше не рисуются принудительно сверху и служат чистым ID.\n• **Мультивыделение рамкой и копирование между скриптами**: зажатие ЛКМ на пустом месте в GUI-редакторе и Проводнике выделяет элементы рамкой; `Ctrl+C` / `Ctrl+V` переносят выбранные элементы со всеми свойствами между разными `.sc` файлами.\n• **PlayerAnimator в GUI + глобальный `~~vector(...)` + Tab-автодополнение ресурсов**: параметр `anim \"ns:клип\"` проигрывает анимации PlayerAnimator прямо на 3D-превью игрока в меню/HUD, `~~vector(x, y, z)` работает во всех командах спавна/телепорта/поводков/меток без промежуточных переменных, а ввод `namespace:` подсказывает модели, текстуры, анимации и звуки из ресурсов.",
      en: "Studio & language upgrades in **v1.1.0**:\n• **Uniform Box Styling** (`bg`, `gradient`, `border`, `border_width`, `radius`, `shadow`, `blur`) across `button`, `input`, `slider`, `toggle`, and `list`.\n• **One-click `+ HUD` creation** and `GUI Screen / HUD Overlay` mode switch in Studio's GUI Builder; screen titles now act strictly as clean IDs.\n• **Marquee multi-selection & cross-script Copy/Paste (`Ctrl+C` / `Ctrl+V`)** in Studio.\n• **PlayerAnimator on GUI player previews (`anim`)**, **global `~~vector(dx, dy, dz)`** across all position clauses, and **live resource Tab-autocomplete**."
    },
    example: `open screen "cyber_login" to player:
	input "nick" at 0 -10 size 160x20 anchor center placeholder "Введите позывной..." bg #CC0F172A border #FF38BDF8 radius 5
	button "&bПодключиться" at 0 20 size 160x22 anchor center bg #EE0284C7 gradient #EE2563EB horizontal border #FF7DD3FC radius 6 shadow close`,
    since: "1.1.0", related: ["screen-box", "screen-gui-builder", "screen-entity-player"]
  },
  {
    id: "expr-extended-110", category: "expressions",
    name: {
      ru: "Расширенные выражения (player's world, biome, velocity, distance, tps), %выражение% и экранирование %%текст%%",
      en: "Extended Expressions (player's world, biome, velocity, distance, tps), %expression% & %%text%% Escaping"
    },
    syntax: [
      "<owner>'s <property> | <property> of <target>",
      "\"%<expression>%\" | \"%%literal%%\"",
      "name|lore|amount|durability|max durability|custom model data of <owner>'s tool|offhand|slot <N>",
      "distance between <A> and <B> | block at <location> | highest y at <location>"
    ],
    desc: {
      ru: "В **v1.1.0** язык выражений значительно расширен:\n• **Универсальные формы `<владелец>'s <свойство>` и `<свойство> of <сущность>`**: работают не только для `player`, но и для `victim`, `attacker`, `shooter`, `targeted entity`, `targeted player`, `clicked entity`, `last spawned entity`, параметров функций и ников игроков.\n• **Любое выражение прямо внутри `%...%`**: в кавычках можно писать `\"%player's world%\"`, `\"%tps%\"`, `\"%distance between player and targeted block%\"`, `\"%round(player's health)%\"` и т.д.\n• **Контроль ошибок**: если указано несуществующее выражение (например, `\"%player's banana%\"`), ScriptCraft сразу покажет всплывающее уведомление и запишет строку в Журнал Студии.\n• **Экранирование двойным процентом `%%`**: запись `%%тест%%` выводится буквально как текст `%тест%` (а `100%%` — как `100%`) без попытки вычислить выражение.",
      en: "Expanded expression engine in **v1.1.0**:\n• **Possessive `<owner>'s <prop>` & `<prop> of <entity>`** across players, `victim`, `attacker`, `targeted entity`, `clicked entity`, `last spawned entity`, function params, and player names.\n• **Any expression inside `%...%`** in strings (`\"%player's world%\"`, `\"%tps%\"`, `\"%distance between player and targeted block%\"`).\n• **Unknown expression alerts**: typos or non-existent expressions trigger an immediate toast notification and Studio Journal entry.\n• **Double-percent escaping `%%`**: `%%text%%` outputs literal `%text%` (`100%%` -> `100%`) as plain text."
    },
    example: `command /info:
	send "&7Мир: &b%player's world% &8(%player's biome%) &7| TPS: &a%tps%"
	send "&7Дистанция до блока: &e%distance between player and targeted block% м"
	send "&7Шанс крита: &6100%% &8| Буквальный тег: &f%%тест%%"`,
    since: "1.1.0", related: ["eff-send-quick-110"]
  },
  {
    id: "eff-send-quick-110", category: "effects",
    name: {
      ru: "Быстрый send без 'to player' и проверка выражений через ? в чате",
      en: "Quick send Without 'to player' & Live ? Expression Testing in Chat"
    },
    syntax: [
      "send \"<text>\" [to <target>] | send <expression> [to <target>]",
      "send actionbar <\"text\" | expression> [to <target>] | send title <\"text\" | expression> [with subtitle <...>] [to <target>]",
      "?send <expression> | ?= <expression>"
    ],
    desc: {
      ru: "Для максимального удобства отладки и написания скриптов:\n• **`to player` больше не обязателен** в `send`, `message`, `print`, `send actionbar` и `send title` (а также в `?heal`, `?feed`, `?extinguish`, `?clear inventory`, `?clear effects`, `?reset camera`) — по умолчанию действие применяется сразу к текущему игроку.\n• **Проверка любого `expression` без кавычек и процентов**: в скриптах и через префикс эффект-команд `?` в чате можно писать напрямую `?send targeted player`, `?send player's world`, `?send nbt of player's tool`, `?send 2 + 2 * 5` (или коротко `?= player's world`). Если такого выражения не существует, мод сразу выведет уведомление.",
      en: "Streamlined messaging and live REPL debugging:\n• **Optional `to player`** on `send`, `message`, `print`, `send actionbar`, `send title`, `heal`, `feed`, `clear inventory`, `clear effects`, and `reset camera`.\n• **Bare expressions without quotes or `%`**: run `?send targeted player`, `?send player's world`, `?send tps` (or `?= player's world`) directly in chat. Invalid expressions immediately notify you."
    },
    example: `# В чате игры (эффект-команды с префиксом ?):
# ?send ""
# ?send targeted player
# ?send player's world
# ?send distance between player and targeted block
# ?= tps

# В .sc скрипте:
command /lookwho:
	send targeted player`,
    since: "1.1.0", related: ["expr-extended-110"]
  },
  {
    id: "event-tab-complete", category: "events",
    name: {
      ru: "Автодополнение команды по Tab (on tab complete of /команда:)",
      en: "Command Tab Completion Event (on tab complete of /command:)"
    },
    syntax: [
      "on tab complete of /<command>:",
      "on tab complete of /<command1> or /<command2>:",
      "on tab complete:"
    ],
    desc: {
      ru: "Срабатывает на сервере каждый раз, когда игрок набирает аргументы указанной команды (или любой команды при `on tab complete:`) и запрашивает подсказки клавишей `Tab`.\n• Внутри события доступен **весь функционал ScriptCraft**: `player` (игрок, вводящий команду), проверки прав (`if player has permission \"td.admin\":`), переменные, списки `{list::*}`, вызовы функций и условия по уже введённым аргументам (`if arg-1 is \"arena\":`).\n• Контекстные значения: `arg-1`, `arg-2`, ... — уже набранные слова после имени команды; `%position%` (`%tab-position%`) — номер аргумента (1, 2, 3...), на котором сейчас стоит курсор; `%command%` — введённая команда или алиас.\n• `cancel event` или `clear tab completions` полностью скрывает подсказки.",
      en: "Fires on the server whenever a player types arguments for the specified command (or any command with `on tab complete:`) and requests `Tab` suggestions.\n• Full **ScriptCraft runtime support** inside the handler: `player`, permission checks (`if player has permission \"td.admin\":`), variables, list variables `{list::*}`, functions, and conditions on previously typed arguments (`if arg-1 is \"arena\":`).\n• Context values: `arg-1`, `arg-2`, ... hold the typed tokens; `%position%` (`%tab-position%`) is the 1-based argument index currently being completed; `%command%` is the typed command/alias.\n• `cancel event` or `clear tab completions` hides all suggestions."
    },
    example: `on tab complete of /td:
	set tab completions for position 1 to "join", "leave" and "top"
	if player has permission "td.admin":
		add "create", "delete" and "reload" to tab completions for position 1

	if arg-1 is "join" or "delete":
		set tab completions for position 2 to {td_arenas::*}
	if arg-1 is "create":
		set tab completions for position 3 to "тест" and "тест2"`,
    since: "1.1.4", related: ["eff-tab-completions", "struct-auto-tab-complete", "struct-command", "cond-permission"]
  },
  {
    id: "eff-tab-completions", category: "effects",
    name: {
      ru: "Управление подсказками Tab (set / add / remove / clear tab completions)",
      en: "Modify Tab Completions (set / add / remove / clear tab completions)"
    },
    syntax: [
      "set tab completions [for position <N>] to <val1> [and|, <val2> ...]",
      "add <val1> [and|, <val2> ...] to tab completions [for position <N>]",
      "remove <val1> [and|, <val2> ...] from tab completions [for position <N>]",
      "clear tab completions [for position <N>]"
    ],
    desc: {
      ru: "Задаёт, дополняет, фильтрует или очищает список вариантов автодополнения внутри `on tab complete`.\n• **Любые источники значений**: можно передавать строки в кавычках (`\"тест\" and \"тест2\"`), одиночные переменные (`{default_arena}`), **переменные-списки целиком** (`{arenas::*}` или `{-maps::*}` — все элементы списка развернутся автоматически!) и любые выражения.\n• **Точная позиция `for position <N>`**: указывает номер аргумента после команды (`1` — первый аргумент, `2` — второй, `3` — третий и т.д.). Номер позиции тоже может быть числом, переменной или выражением. Если `for position` не указан — действие применяется к текущей позиции курсора (`%position%`).\n• Автоматическая фильтрация по префиксу: игроку показываются те варианты из списка, которые начинаются с уже введённых букв.",
      en: "Sets, appends to, removes from, or clears the suggestion list inside `on tab complete`.\n• **Flexible value sources**: accepts quoted strings (`\"test1\" and \"test2\"`), single variables (`{default_arena}`), **entire list variables** (`{arenas::*}` or `{-maps::*}` — automatically expands every element!), and arbitrary expressions.\n• **Position targeting `for position <N>`**: targets the 1-based argument index (`1`, `2`, `3`, ...). Omit `for position` to target the active cursor position (`%position%`).\n• Automatic prefix filtering matches suggestions against characters already typed by the player."
    },
    example: `on tab complete of /kit:
	# Позиция 1: все наборы из переменной-списка + бонусный набор для VIP
	set tab completions for position 1 to {kits::*}
	if player has permission "server.vip":
		add {vip_kits::*} and "legendary" to tab completions for position 1
	remove "disabled_kit" from tab completions for position 1

	# Позиция 3: фиксированные режимы + значение из переменной
	set tab completions for position 3 to "тест" and "тест2" and {custom_mode}`,
    since: "1.1.4", related: ["event-tab-complete", "struct-auto-tab-complete", "expr-variable"]
  },
  {
    id: "struct-auto-tab-complete", category: "structures",
    name: {
      ru: "Умный auto tab complete: true/false и аргумент <offline player>",
      en: "Smart auto tab complete: true/false & <offline player> Argument"
    },
    syntax: [
      "command /<name> <args>:\n\tauto tab complete: true | false",
      "command /<name> <offline player> [text]:"
    ],
    desc: {
      ru: "Два удобных инструмента для объявления команд (**обновлено в v1.3.6**):\n• **`auto tab complete: true | false`**: свойство внутри `command /...:`. При `true` встроенный анализатор AST автоматически исследует тело вашей команды и сам предлагает аргументы в чате:\n  — находит сравнения `if arg-1 is \"start\" or \"stop\":` и защитные проверки `if arg-2 is not \"main\": stop`;\n  — подтягивает живые значения и ключи из списков при `if {arenas::*} contains arg-2:` и `if {kits::*} has key arg-1:`;\n  — учитывает вложенные ветки и права игрока (`if arg-1 is \"admin\":` + `if player has permission \"...\":` предложат `arg-2` только подходящему игроку и только после ввода `admin`!);\n  — распознаёт `arg-N parsed as player / offline player / item / world / boolean`. При `auto tab complete: false` все автоматические подсказки команды отключаются.\n• **Тип аргумента `<offline player>` (исправлено в v1.3.6)**: принимает **как онлайн-, так и оффлайн-игроков** (в отличие от `<player>`, который требует игрока в сети). В Tab-дополнении подсказывает сначала онлайн-игроков, затем всех известных оффлайн-игроков из `usercache.json`, сессии и бан-листа. Внутри команды можно проверять и живых, и неживых игроков: `if arg-1 is online:`, `if arg-1 is offline:`, `if arg-1 has permission \"...\":`, `if arg-1 is in group \"...\":`, `if arg-1 is banned:`.",
      en: "Two command declaration tools (**updated in v1.3.6**):\n• **`auto tab complete: true | false`**: command property inside `command /...:`. When `true`, ScriptCraft's AST analyzer inspects your command body and automatically suggests valid arguments:\n  — extracts literals/expressions from `if arg-1 is \"start\" or \"stop\":` and guard clauses `if arg-2 is not \"main\": stop`;\n  — expands live list values/keys from `if {arenas::*} contains arg-2:` and `if {kits::*} has key arg-1:`;\n  — prunes nested branches dynamically using previously typed arguments and player permissions (`if player has permission \"...\":`);\n  — detects `arg-N parsed as player / offline player / item / world / boolean`. Setting `false` disables all automatic suggestions.\n• **`<offline player>` argument type (fixed in v1.3.6)**: accepts **both online and offline players** (unlike `<player>`, which requires an online player). Tab completion suggests online players first, followed by cached offline players from `usercache.json`, session cache, and the ban list. Inside the command, you can check both online and offline targets via `if arg-1 is online:`, `if arg-1 is offline:`, `if arg-1 has permission \"...\":`, `if arg-1 is in group \"...\":`, and `if arg-1 is banned:`."
    },
    example: {
      ru: `# 1. Автоматический поиск возможных аргументов (auto tab complete: true)
command /cutscene <player> <text>:
	auto tab complete: true
	if arg-2 is not "main" or "intro":
		reply "&cДоступные катсцены: main, intro"
		stop
	play cutscene for arg-1 points "8 -45 49; 8 -45 30" for 6 seconds

# 2. Команда для онлайн и оффлайн игроков (<offline player>)
command /checkrole <offline player>:
	permission: server.moder
	if arg-1 is online:
		reply "&aИгрок &f%arg-1% &aсейчас в сети!"
	else if arg-1 is offline:
		reply "&7Игрок &f%arg-1% &7сейчас оффлайн"
	if arg-1 has permission "role.admin":
		reply "&6У %arg-1% есть право role.admin"`,
      en: `# 1. Automatic argument discovery (auto tab complete: true)
command /cutscene <player> <text>:
	auto tab complete: true
	if arg-2 is not "main" or "intro":
		reply "&cAvailable cutscenes: main, intro"
		stop
	play cutscene for arg-1 points "8 -45 49; 8 -45 30" for 6 seconds

# 2. Command accepting both online and offline players (<offline player>)
command /checkrole <offline player>:
	permission: server.moder
	if arg-1 is online:
		reply "&aPlayer &f%arg-1% &ais currently online!"
	else if arg-1 is offline:
		reply "&7Player &f%arg-1% &7is currently offline"
	if arg-1 has permission "role.admin":
		reply "&6%arg-1% has permission role.admin"`
    },
    since: "1.1.4", related: ["struct-command", "event-tab-complete", "eff-tab-completions", "expr-parsed-as"]
  },
  {
    id: "expr-parsed-as", category: "expressions",
    name: {
      ru: "Приведение типов: <выражение> parsed as <тип> (player, offline player, integer...)",
      en: "Type Parsing: <expression> parsed as <type> (player, offline player, integer...)"
    },
    syntax: [
      "<expression> parsed as player",
      "<expression> parsed as offline player",
      "<expression> parsed as timespan | duration | time span",
      "<expression> parsed as integer | number | boolean | text | item | block | world"
    ],
    desc: {
      ru: "Преобразует текстовое выражение (например, `arg-1` типа `<text>` или переменную `{input}`) в нужный игровой тип. Если преобразование невозможно — возвращает `<none>` (`is not set`), поэтому результат легко проверять через `if ... is set:`!\n• **`parsed as player`** (`online player`): ищет игрока **в сети** по нику или UUID. Если игрок онлайн — его сразу можно использовать как цель в любых эффектах и условиях (`heal arg-1 parsed as player`, `send \"Привет!\" to (arg-1 parsed as player)`, `if arg-1 parsed as player has permission \"vip\":`). Если игрока нет на сервере — вернёт `<none>`.\n• **`parsed as offline player`**: распознаёт профиль оффлайн-игрока (из `usercache.json` или валидный ник Minecraft), позволяя узнавать `uuid of (arg-1 parsed as offline player)`, проверять бан (`is banned`) или выдавать группы/права LuckPerms оффлайн.\n• **`parsed as timespan`** (`duration`, `time span`, **v1.3.4**): разбирает длительность вроде `\"10m\"`, `\"1d 2h 30m\"`, `\"30 seconds\"`, `\"40 ticks\"`, `\"1 minute and 30 seconds\"` в объект интервала времени (поддерживает `add`/`remove`, сравнения `<= 0 seconds`, `wait {_t}` и читаемый вывод в чат!).\n• **`parsed as integer` / `number` / `boolean` / `item` / `block` / `world`**: безопасно проверяет и приводит строку к целому/дробному числу, логическому значению, существующему предмету, блоку или загруженному миру сервера.",
      en: "Parses a text value (such as a `<text>` command argument `arg-1` or `{input}` variable) into a target type, returning `<none>` (`is not set`) if invalid.\n• **`parsed as player`** (`online player`): resolves an **online** player by name or UUID. Works directly as a target in effects and conditions (`heal arg-1 parsed as player`, `if arg-1 parsed as player has permission \"vip\":`). Returns `<none>` if the player is offline.\n• **`parsed as offline player`**: resolves an offline/known player profile (`usercache.json` or valid MC username), supporting `uuid of (arg-1 parsed as offline player)`, `is banned`, and offline LuckPerms actions.\n• **`parsed as timespan`** (`duration`, `time span`, **v1.3.4**): parses durations like `\"10m\"`, `\"1d 2h 30m\"`, `\"30 seconds\"`, `\"40 ticks\"`, or `\"1 minute and 30 seconds\"` into a timespan value supporting `add`/`remove`, comparisons like `<= 0 seconds`, `wait {_t}`, and human-readable chat output.\n• **`parsed as integer` / `number` / `boolean` / `item` / `block` / `world`**: safely validates and converts strings into numbers, booleans, registered items/blocks, or loaded dimensions."
    },
    example: `command /manage <text> [text]:
	permission: 2
	# Если arg-1 сейчас онлайн — лечим его напрямую!
	set {-online_target} to arg-1 parsed as player
	if {-online_target} is set:
		if arg-2 parsed as integer is set:
			heal {-online_target} by (arg-2 parsed as integer)
		else:
			heal {-online_target}
		reply "&aОнлайн-игрок %{-online_target}% исцелён!"
		stop

	# Иначе пробуем обработать как оффлайн-игрока
	set {-off_target} to arg-1 parsed as offline player
	if {-off_target} is set:
		reply "&eИгрок %{-off_target}% оффлайн (UUID: %uuid of (arg-1 parsed as offline player)%)"
	else:
		reply "&cНекорректный ник игрока: %arg-1%"`,
    since: "1.1.4", related: ["struct-command", "struct-auto-tab-complete", "cond-var-set", "target-named"]
  },
  {
    id: "screen-anim-chains", category: "screen",
    name: {
      ru: "Клиентские цепочки UI-анимаций (anim_after / stay / stagger)",
      en: "Client-Side UI Animation Chains (anim_after / stay / stagger)"
    },
    syntax: [
      "<element> ... anim_after \"<element_id>\" [anim_delay <ms>]",
      "<element> ... anim_after \"<element_id>:enter|text|exit\" [anim_delay <-5000..15000>]",
      "<element> ... stay <ms | 2.5s | 50t> [exit_anim <anim>]",
      "<element> ... stagger <ms> [group \"<group_name>\"]"
    ],
    desc: {
      ru: "Декларативный клиентский таймлайн анимаций для элементов GUI (`open screen`), HUD (`create hud`), 3D-экранов (`create world screen`) и ванильных оверлеев (`overlay screen`). Выполняется **100% на клиенте при 60–240 FPS** — больше не нужно писать серверные `wait 15 ticks` и вручную отправлять пакеты показа/скрытия!\n• **`anim_after \"<id>[:enter|text|exit]\"`** (алиасы `after`, `after_anim`) — запускает появление элемента строго после завершения фазы другого элемента на том же экране/HUD: `\"card_bg\"` или `\"card_bg:enter\"` (после появления), `\"title:text\"` (после окончания печатания `typewriter` / `decode` / `scramble_in` / `matrix`), `\"banner:exit\"` (после завершения вылета/автоскрытия). Встроена защита от циклов и опечаток ID.\n• **Отрицательный `anim_delay` (нахлёст):** в паре с `anim_after` можно указать отрицательную задержку от `-5000` до `15000` мс (например `anim_after \"card_bg\" anim_delay -120`), чтобы следующий элемент плавно начинался чуть раньше конца предыдущего.\n• **`stay <мс | 2.5s | 50t>`** (алиасы `anim_stay`, `auto_hide`) — клиентское время жизни элемента после его появления: по истечении автоматически проигрывается `exit_anim` (или `fade_out`) и элемент исчезает без единого серверного таймера! (Примечание: `stay open` продолжает работать как синоним `keep open`.)\n• **`stagger <мс>`** (алиасы `group_stagger`, `anim_stagger`) — автоматический каскад задержки для элементов одной группы (`group \"...\"`) или одного экрана (0 мс, +N мс, +2N мс...).\n• **Поддержка в Studio:** во вкладке «Анимации» доступны выпадающий список **`Посл:`** (подставляет все ID и `:text`/`:exit` фазы экрана), поля **`Зад`**, **`Каск`**, **`Автоскрытие (мс)`** и кнопка **`▶ Цепь`** для живого проигрывания всей цепочки прямо на холсте.",
      en: "Declarative client-side animation timeline for GUI (`open screen`), HUD (`create hud`), 3D World Screens (`create world screen`), and Vanilla Overlays (`overlay screen`). Runs **100% client-side at 60–240 FPS** with zero server `wait` timers or extra show/hide packets.\n• **`anim_after \"<id>[:enter|text|exit]\"`** (aliases `after`, `after_anim`) — starts this element right after another element in the same screen/HUD finishes its phase: `\"card_bg\"` or `\"card_bg:enter\"` (after enter), `\"title:text\"` (after `typewriter` / `decode` / `scramble_in` / `matrix` finishes revealing), or `\"banner:exit\"` (after exit/auto-hide finishes). Built-in cycle and typo timeout protection prevents stuck elements.\n• **Negative `anim_delay` (overlap):** when paired with `anim_after`, `anim_delay` accepts `-5000..15000` ms (e.g. `anim_after \"card_bg\" anim_delay -120`) so the next element smoothly overlaps the end of its parent.\n• **`stay <ms | 2.5s | 50t>`** (aliases `anim_stay`, `auto_hide`) — client-side lifetime after entering: automatically triggers `exit_anim` (or `fade_out`) and hides the element cleanly without server timers. (`stay open` remains an alias of `keep open`.)\n• **`stagger <ms>`** (aliases `group_stagger`, `anim_stagger`) — automatically cascades start delays across elements sharing a `group` or screen (0ms, +Nms, +2Nms...).\n• **Studio UI:** the Animations inspector provides the **`Aftr:`** dropdown (auto-listing element IDs plus `:text`/`:exit` phases), **`Dly`**, **`Stg`**, **`Stay ms`** fields, and **`▶ Chain`** button to preview the entire timeline live on canvas."
    },
    example: {
      ru: `# Тост-уведомление с цепочкой анимаций и клиентским автоскрытием (0 серверных wait!)
command /toast:
	create hud "quest_toast" for player:
		box at 0 26 size 210x48 anchor top color #E60F172A border #FF38BDF8 radius 8 shadow blur layer 0 id toast_bg design nanovg enter_anim elastic_pop exit_anim slide_fade_up stay 3.5s
		text "&b&lНОВОЕ ЗАДАНИЕ" at 0 18 anchor top shadow layer 1 id toast_hdr design nanovg text_anim scramble_in text_speed 1.8 anim_after "toast_bg" anim_delay -100 stay 3.2s exit_anim fade_out
		text "&7Найдите ключ-карту 2-го уровня" at 0 34 anchor top shadow layer 1 id toast_sub design nanovg enter_anim slide_fade_up anim_after "toast_hdr:text" anim_delay -60 stay 2.8s exit_anim fade_out

# Каскад кнопок меню через stagger без ручного подсчёта anim_delay
command /cascade_menu:
	open screen "Каскад" to player:
		button "&a1. Профиль" at 0 -30 size 150x22 group "menu_btns" design nanovg enter_anim slide_fade_left stagger 75 hover_anim corner_brackets close
		button "&e2. Навыки" at 0 0 size 150x22 group "menu_btns" design nanovg enter_anim slide_fade_left stagger 75 hover_anim corner_brackets close
		button "&b3. Настройки" at 0 30 size 150x22 group "menu_btns" design nanovg enter_anim slide_fade_left stagger 75 hover_anim corner_brackets close`,
      en: `# Self-dismissing toast HUD with chained animations and client auto-hide (zero server wait!)
command /toast:
	create hud "quest_toast" for player:
		box at 0 26 size 210x48 anchor top color #E60F172A border #FF38BDF8 radius 8 shadow blur layer 0 id toast_bg design nanovg enter_anim elastic_pop exit_anim slide_fade_up stay 3.5s
		text "&b&lNEW OBJECTIVE" at 0 18 anchor top shadow layer 1 id toast_hdr design nanovg text_anim scramble_in text_speed 1.8 anim_after "toast_bg" anim_delay -100 stay 3.2s exit_anim fade_out
		text "&7Find the Level-2 Keycard" at 0 34 anchor top shadow layer 1 id toast_sub design nanovg enter_anim slide_fade_up anim_after "toast_hdr:text" anim_delay -60 stay 2.8s exit_anim fade_out

# Auto-cascading menu buttons via stagger without manual anim_delay math
command /cascade_menu:
	open screen "Cascade" to player:
		button "&a1. Profile" at 0 -30 size 150x22 group "menu_btns" design nanovg enter_anim slide_fade_left stagger 75 hover_anim corner_brackets close
		button "&e2. Skills" at 0 0 size 150x22 group "menu_btns" design nanovg enter_anim slide_fade_left stagger 75 hover_anim corner_brackets close
		button "&b3. Settings" at 0 30 size 150x22 group "menu_btns" design nanovg enter_anim slide_fade_left stagger 75 hover_anim corner_brackets close`
    },
    since: "1.5.4", related: ["screen-ui-animations", "hud-look-inspect", "hud-create", "eff-open-screen", "screen-vanilla-overlay"]
  },
  {
    id: "screen-ui-animations", category: "screen",
    name: {
      ru: "Плавные UI-анимации элементов и списков (Vanilla + NanoVG)",
      en: "Smooth UI Element & List Animations (Vanilla + NanoVG)"
    },
    syntax: [
      "<element> ... hover_anim scale|lift|press|slide_*|glow|border_glow|neon_border|shimmer|scanline|bounce|heartbeat|shake|tilt|pulse|underline|rubber|wobble|flash|magnetic|float_up|swing|glitch_hover|prism|skew_x|elastic_scale|elevate|ripple|corner_brackets|aura|double_border",
      "<element> ... enter_anim fade|pop|slide_*|drop_in|rise_in|swing_in|glitch_in|zoom_in|zoom_out|bounce_in|flip_in|rotate_in|expand_x|expand_y|elastic_pop|slide_fade_*|curtain_left|curtain_right|unfold_x|unfold_y|spiral_in|squash_in|skew_in|slam_in|pixel_snap",
      "<element> ... exit_anim fade_out|shrink|fly_*|zoom_out|rotate_out|collapse|slide_fade_*|glitch_out|flip_out|elastic_out|spiral_out|squash_out|drop_out|curtain_out|evaporate",
      "<element> ... idle_anim float|bob|pulse|heartbeat|glow|neon_border|shimmer|scanline|stripes|sway|tilt_wave|breathe|blink|spin|jitter|orbit|wave_y|glow_pulse|rainbow_border|radar_sweep|pendulum|levitate|glitch_idle|sparkle|flicker_neon|heartbeat_glow|marquee_border",
      "list ... list_anim glide|accent_bar|wave|shimmer|scanline|pop|slide_indent|glow_row|cascade|stagger_pop|elastic_glide|neon_rail|slide_left_reveal|flip_in|depth_lift|aurora_hover|ripple_row|bracket_focus|type_reveal|magnetic_row",
      "<element|row> ... text_anim typewriter|typewriter_cursor|decode|wave|rainbow|glitch|flicker|fade_chars|slide_chars|bounce_chars|shimmer_text|neon_pulse|matrix|scramble_in|color_wave|rgb_glow|shake_text|pulse_chars [text_speed <0.1..5.0>] [text_loop]",
      "<element> ... in_ms <ms> out_ms <ms> hover_ms <ms> anim_delay <ms> anim_speed <0.1..5.0> anim_amp <0.1..3.0> anim_ease ease_out|ease_in|ease_in_out|spring|smooth|bounce|elastic|back_out|expo_out|cubic_out|linear",
      "<element> ... [anim_after \"<id>[:enter|text|exit]\"] [stay <ms|2.5s>] [stagger <ms>] [anim_color #AARRGGBB]",
      "<element> ... [hover_speed|idle_speed|list_speed <0.1..5.0>] [hover_amp|enter_amp|exit_amp|idle_amp|text_amp|list_amp <0.1..3.0>] [hover_delay|exit_delay|idle_delay|text_delay|list_delay <ms>]"
    ],
    desc: {
      ru: "Встроенный 60–240 FPS движок плавных UI-анимаций для любых элементов GUI (`open screen`), HUD (`create hud`), 3D-экранов (`create world screen`), ванильных оверлеев (`overlay screen`) и живого предпросмотра в Studio GUI Editor. Работает в **Vanilla**, **NanoVG** и с кастомными `.ttf`/`.otf` шрифтами:\n• **`hover_anim` (33 вариации, +12 в v1.5.4)** — `scale`, `lift`, `press`, `slide_up/down/left/right`, `glow`, `border_glow`, `neon_border`, `shimmer`, `scanline`, `bounce`, `heartbeat`, `shake`, `tilt`, `pulse`, `underline`, `rubber`, `wobble`, `flash`, а также новые `magnetic`, `float_up`, `swing`, `glitch_hover`, `prism`, `skew_x`, `elastic_scale`, `elevate`, `ripple`, `corner_brackets`, `aura`, `double_border`.\n• **`enter_anim` (31 вариация, +14 в v1.5.4)** — `fade`, `pop`, `slide_*`, `drop_in`, `rise_in`, `swing_in`, `glitch_in`, `zoom_in/out`, `bounce_in`, `flip_in`, `rotate_in`, `expand_x/y`, плюс `elastic_pop`, `slide_fade_up/down/left/right`, `curtain_left/right`, `unfold_x/y`, `spiral_in`, `squash_in`, `skew_in`, `slam_in`, `pixel_snap`.\n• **`exit_anim` (21 вариация, +12 в v1.5.4)** — `fade_out`, `shrink`, `fly_*`, `zoom_out`, `rotate_out`, `collapse`, плюс `slide_fade_up/down/left/right`, `glitch_out`, `flip_out`, `elastic_out`, `spiral_out`, `squash_out`, `drop_out`, `curtain_out`, `evaporate`.\n• **`idle_anim` (27 вариаций, +12 в v1.5.4)** — `float`, `bob`, `pulse`, `heartbeat`, `glow`, `neon_border`, `shimmer`, `scanline`, `stripes`, `sway`, `tilt_wave`, `breathe`, `blink`, `spin`, `jitter`, плюс `orbit`, `wave_y`, `glow_pulse`, `rainbow_border`, `radar_sweep`, `pendulum`, `levitate`, `glitch_idle`, `sparkle`, `flicker_neon`, `heartbeat_glow`, `marquee_border`.\n• **`list_anim` (20 вариаций, +10 в v1.5.4)** — `glide`, `accent_bar`, `wave`, `shimmer`, `scanline`, `pop`, `slide_indent`, `glow_row`, `cascade`, `stagger_pop`, плюс `elastic_glide`, `neon_rail`, `slide_left_reveal`, `flip_in`, `depth_lift`, `aurora_hover`, `ripple_row`, `bracket_focus`, `type_reveal`, `magnetic_row`.\n• **`text_anim` (18 вариаций, +10 в v1.5.4)** — `typewriter`, `typewriter_cursor`, `decode`, `wave`, `rainbow`, `glitch`, `flicker`, `fade_chars`, плюс `slide_chars`, `bounce_chars`, `shimmer_text`, `neon_pulse`, `matrix`, `scramble_in`, `color_wave`, `rgb_glow`, `shake_text`, `pulse_chars` (+ `text_speed`, `text_amp`, `text_delay`, `text_loop`).\n• **Кривые (`anim_ease`), цепочки (`anim_after`/`stay`/`stagger`) и тонкий контроль (v1.5.1–1.5.4):** 11 кривых плавности (`ease_out`, `ease_in`, `ease_in_out`, `spring`, `smooth`, `bounce`, `elastic`, `back_out`, `expo_out`, `cubic_out`, `linear`), клиентские цепочки (`anim_after`, `stay`, `stagger`), общие и индивидуальные `speed`/`amp`/`delay` и цвет акцента **`anim_color #AARRGGBB`**.",
      en: "Built-in 60–240 FPS UI animation engine for GUI (`open screen`), HUD (`create hud`), 3D World Screens (`create world screen`), Vanilla Overlays (`overlay screen`), and live Studio GUI Editor preview. Works across **Vanilla**, **NanoVG**, and custom `.ttf`/`.otf` fonts:\n• **`hover_anim` (33 variations, +12 in v1.5.4)** — `scale`, `lift`, `press`, `slide_up/down/left/right`, `glow`, `border_glow`, `neon_border`, `shimmer`, `scanline`, `bounce`, `heartbeat`, `shake`, `tilt`, `pulse`, `underline`, `rubber`, `wobble`, `flash`, plus `magnetic`, `float_up`, `swing`, `glitch_hover`, `prism`, `skew_x`, `elastic_scale`, `elevate`, `ripple`, `corner_brackets`, `aura`, `double_border`.\n• **`enter_anim` (31 variations, +14 in v1.5.4)** — `fade`, `pop`, `slide_*`, `drop_in`, `rise_in`, `swing_in`, `glitch_in`, `zoom_in/out`, `bounce_in`, `flip_in`, `rotate_in`, `expand_x/y`, plus `elastic_pop`, `slide_fade_up/down/left/right`, `curtain_left/right`, `unfold_x/y`, `spiral_in`, `squash_in`, `skew_in`, `slam_in`, `pixel_snap`.\n• **`exit_anim` (21 variations, +12 in v1.5.4)** — `fade_out`, `shrink`, `fly_*`, `zoom_out`, `rotate_out`, `collapse`, plus `slide_fade_up/down/left/right`, `glitch_out`, `flip_out`, `elastic_out`, `spiral_out`, `squash_out`, `drop_out`, `curtain_out`, `evaporate`.\n• **`idle_anim` (27 variations, +12 in v1.5.4)** — `float`, `bob`, `pulse`, `heartbeat`, `glow`, `neon_border`, `shimmer`, `scanline`, `stripes`, `sway`, `tilt_wave`, `breathe`, `blink`, `spin`, `jitter`, plus `orbit`, `wave_y`, `glow_pulse`, `rainbow_border`, `radar_sweep`, `pendulum`, `levitate`, `glitch_idle`, `sparkle`, `flicker_neon`, `heartbeat_glow`, `marquee_border`.\n• **`list_anim` (20 variations, +10 in v1.5.4)** — `glide`, `accent_bar`, `wave`, `shimmer`, `scanline`, `pop`, `slide_indent`, `glow_row`, `cascade`, `stagger_pop`, plus `elastic_glide`, `neon_rail`, `slide_left_reveal`, `flip_in`, `depth_lift`, `aurora_hover`, `ripple_row`, `bracket_focus`, `type_reveal`, `magnetic_row`.\n• **`text_anim` (18 variations, +10 in v1.5.4)** — `typewriter`, `typewriter_cursor`, `decode`, `wave`, `rainbow`, `glitch`, `flicker`, `fade_chars`, plus `slide_chars`, `bounce_chars`, `shimmer_text`, `neon_pulse`, `matrix`, `scramble_in`, `color_wave`, `rgb_glow`, `shake_text`, `pulse_chars` (+ `text_speed`, `text_amp`, `text_delay`, `text_loop`).\n• **Easings (`anim_ease`), chains (`anim_after`/`stay`/`stagger`) & per-category tuning (v1.5.1–1.5.4):** 11 easing curves (`ease_out`, `ease_in`, `ease_in_out`, `spring`, `smooth`, `bounce`, `elastic`, `back_out`, `expo_out`, `cubic_out`, `linear`), client animation chains, global and per-category `speed`/`amp`/`delay`, and accent tint **`anim_color #AARRGGBB`**."
    },
    example: {
      ru: `command /animdemo:
	open screen "Анимации" to player:
		box at 0 0 size 240x190 color #D9111827 border #38BDF8 radius 10 design nanovg id bg_box enter_anim elastic_pop idle_anim radar_sweep anim_speed 1.2
		text "&b&lВремя: %client_time_sec%" at 0 -76 shadow id title_txt enter_anim slide_fade_down text_anim shimmer_text text_speed 1.4 anim_after "bg_box" anim_delay -80 anim_color #FF22C55E
		list at 0 -10 size 200x88 design nanovg list_anim aurora_hover list_speed 1.5 list_amp 1.2 anim_after "bg_box" anim_color #FFF59E0B:
			row "&fВыживание" run "/say Выживание"
			row "&eАрена PvP" run "/say Арена"
			row "&bТворческий" run "/say Творческий"
		button "&aИграть" at 0 66 size 140x24 color #22C55E design nanovg enter_anim slam_in anim_after "title_txt" hover_anim corner_brackets idle_anim levitate anim_color #FF38BDF8 run "/say Старт!"`,
      en: `command /animdemo:
	open screen "Animations" to player:
		box at 0 0 size 240x190 color #D9111827 border #38BDF8 radius 10 design nanovg id bg_box enter_anim elastic_pop idle_anim radar_sweep anim_speed 1.2
		text "&b&lTime: %client_time_sec%" at 0 -76 shadow id title_txt enter_anim slide_fade_down text_anim shimmer_text text_speed 1.4 anim_after "bg_box" anim_delay -80 anim_color #FF22C55E
		list at 0 -10 size 200x88 design nanovg list_anim aurora_hover list_speed 1.5 list_amp 1.2 anim_after "bg_box" anim_color #FFF59E0B:
			row "&fSurvival" run "/say Survival"
			row "&ePvP Arena" run "/say Arena"
			row "&bCreative" run "/say Creative"
		button "&aPlay" at 0 66 size 140x24 color #22C55E design nanovg enter_anim slam_in anim_after "title_txt" hover_anim corner_brackets idle_anim levitate anim_color #FF38BDF8 run "/say Start!"`
    },
    since: "1.1.9", related: ["screen-anim-chains","screen-text-animations","screen-list-row-boxes","screen-button","screen-text","eff-open-screen","screen-dim-responsive"]
  },
  {
    id: "screen-dim-responsive", category: "screen",
    name: {
      ru: "Затемнение фона меню (dim / no dim) и адаптивный масштаб anchor",
      en: "Screen Background Dimming (dim / no dim) & Responsive Anchor Scaling"
    },
    syntax: [
      "open screen \"<title>\" [dim | no dim] to <target>:",
      "set item of screen element \"<id>\" [slot <mainhand|offhand|helmet|chestplate|leggings|boots>] for <target> to <item{nbt} | none>",
      "play anim \"<ns:anim>\" on screen element \"<id>\" for <target>"
    ],
    desc: {
      ru: "• **`dim` / `no dim`** (`no background`, `transparent`) в заголовке `open screen` управляет стандартным тёмным затемнением экрана позади меню (по умолчанию затемнение включено; с `no dim` мир позади меню остаётся полностью ярким).\n• **Глобальное адаптивное масштабирование по `anchor`**: при маленьком разрешении экрана или большом GUI Scale элементы GUI и HUD автоматически пропорционально масштабируются вокруг своей точки привязки (`center`, `top_left`, `bottom_right` и т.д.), не наезжая друг на друга и не уходя за края экрана.\n• **Динамическое обновление элементов GUI и HUD**: можно на лету менять экипировку (`mainhand`, `offhand`, броню) и запускать анимации у 3D-моделей/игроков (`entity` / `player`), а также менять цвет (`set color`) и рамку (`set border`) без переоткрытия меню.",
      en: "• **`dim` / `no dim`** (`no background`, `transparent`) in the `open screen` header controls the standard dark backdrop behind a menu (enabled by default; `no dim` keeps the world fully visible behind the UI).\n• **Global responsive `anchor` scaling**: on smaller resolutions or larger GUI scales, GUI and HUD elements automatically scale proportionally around their anchor point (`center`, `top_left`, `bottom_right`, etc.) so layouts stay crisp and never clip off-screen.\n• **Dynamic GUI & HUD updates**: change equipped items (`mainhand`, `offhand`, armor) and trigger animations on 3D `entity`/`player` elements, or update `color` and `border` live without reopening the screen."
    },
    example: `command /preview_role:
	open screen "Выбор роли" no dim to player:
		box at 0 0 size 220x150 color #CC0F172A radius 8 design nanovg
		player "%player%" at -50 10 scale 45 id "hero"
		button "&aВыдать меч" at 45 -10 size 95x20 hover_anim lift run GivePreviewSword(player) keep open
		button "&cЗакрыть" at 45 20 size 95x20 hover_anim scale close`,
    since: "1.1.9", related: ["eff-open-screen", "screen-layout", "screen-ui-animations"]
  },
  {
    id: "struct-block-forms-shapes", category: "structures",
    name: {
      ru: "Формы блоков, единый генератор forms:, кастомные хитбоксы и редстоун-сигнал",
      en: "Block Shapes, Single-Define forms: Generator, Custom Hitboxes & Redstone Signal"
    },
    syntax: [
      "define block <id>:\n\tshape: cube | slab | stairs | vertical_slab | pane | slope\n\tforms: slab, stairs, vertical_slab, pane, slope\n\tforms: slab=<custom_slab_id>, stairs=<custom_stairs_id>\n\thitbox: \"x1 y1 z1 x2 y2 z2; x1 y1 z1 x2 y2 z2\" | auto\n\tauto_hitbox: true | false\n\troll: true | false\n\tredstone_power: <0..15>"
    ],
    desc: {
      ru: "Архитектурные формы блоков с автоматической генерацией всех многосоставных состояний, моделей и дропа (поддерживаются обычные блоки и `shape: slab` у 3D Geo-блоков):\n• **`shape:`** — форма самого блока: `cube` (по умолчанию), `slab` (нижний, верхний и сдваиваемый двойной полублок с дропом 2 шт.), `stairs` (нижние/верхние ступеньки + авто-соединение внутренних и внешних углов с соседними ступеньками), `vertical_slab` (вертикальная плита по 4 сторонам со сдваиванием в полный куб), `pane` (стеклянная панель / решётка с 16 состояниями соединения N/E/S/W), `slope` (ступенчатый наклонный пандус с гладкой диагональной гранью при `dynamic: true`).\n• **`forms:`** — не нужно писать 5 отдельных `define block`! Укажите в базовом блоке `forms: slab, stairs, vertical_slab, pane, slope` — мод автоматически создаст все указанные блоки (`<id>_slab`, `<id>_stairs` и т.д.), унаследовав текстуру, физику, свет и `dynamic: true`. Можно задать свои ID через `=` (`forms: slab=white_slab, stairs=white_stairs`).\n• **`hitbox:` / `auto_hitbox: true`** — кастомный составной хитбокс в пикселях Blockbench (`0..16`, несколько параллелепипедов разделяются `;`), автоматически поворачивающийся по `facing` (`horizontal` и `all`). Авто-хитбокс включён **по умолчанию** как для 3D `.geo.json`-блоков, так и для обычных JSON-моделей мебели/пропов/клиньев (отключается только явно через `auto_hitbox: false` или ручной `hitbox:`): хитбокс (с 3D воксельной оптимизацией для высокополигональных Blockbench-моделей и авто-поиском через `blockstates/<id>.json`), коллизия (`collision:`), прочность (`hardness:`), отсутствие X-ray-просветов и звук шагов (`sound:`) автоматически строятся прямо по элементам модели (включая многоблочные модели!). Повёрнутые под углом элементы JSON-модели (например `45°` у треугольных клиньев) также автоматически запекаются поверх `dynamic: true`.\n• **`roll: true`** (синоним `creative_rotate: true`) — разрешает игрокам в креативе поворачивать блок на 90° вокруг его оси (и по крену на вертикальной стене) правым кликом пустой рукой; работает глобально для обычных, `dynamic: true` и 3D Geo-блоков (вместе с их хитбоксами).\n• **`redstone_power: 0..15`** (синонимы `signal:`, `redstone:`) — блок отдаёт постоянный редстоун-сигнал во все стороны (работает и на обычных, и на 3D Geo-блоках, а в онлайне переопределяется эффектом `set redstone power of block`).",
      en: "Multi-state architectural block shapes with automatic blockstate, model, and double-slab drop generation (supported on standard blocks and `shape: slab` on 3D Geo blocks):\n• **`shape:`** — block geometry: `cube` (default), `slab` (bottom, top, and mergeable double slab dropping 2 items), `stairs` (bottom/top + auto-snapping inner & outer corners with neighboring stairs), `vertical_slab` (4-way vertical slab merging into a full block), `pane` (16-mask N/E/S/W connected pane/bars), `slope` (directional ramp with smooth 45° diagonal face when `dynamic: true`).\n• **`forms:`** — no need to write separate `define block` blocks! Add `forms: slab, stairs, vertical_slab, pane, slope` inside one base block and ScriptCraft auto-registers `<id>_slab`, `<id>_stairs`, etc., inheriting texture, light, physics, and `dynamic: true`. Custom IDs are supported via `=` (`forms: slab=white_slab, stairs=white_stairs`).\n• **`hitbox:` / `auto_hitbox: true`** — custom multi-box VoxelShape in Blockbench pixels (`0..16`, boxes separated by `;`), automatically rotated according to `facing` (`horizontal` and `all`). Auto-hitbox is enabled **by default** for both 3D `.geo.json` blocks and custom JSON block models such as furniture, props, and wedges (disable explicitly via `auto_hitbox: false` or a custom `hitbox:`): the VoxelShape (with 3D greedy voxel merging for high-element Blockbench models and automatic `blockstates/<id>.json` model lookup), solidity (`collision:`), occlusion (preventing neighbor X-ray culling), hardness (`hardness:`), and step sounds (`sound:`) are extracted automatically from model elements (including multi-block models!). Angled/rotated JSON model elements (e.g. `45°` triangle wedges) are also automatically baked onto `dynamic: true` chameleon blocks.\n• **`roll: true`** (alias `creative_rotate: true`) — lets Creative-mode players rotate the block 90° around its axis (including wall roll) by right-clicking with an empty hand; works globally for standard, `dynamic: true`, and 3D Geo blocks (including their hitboxes).\n• **`redstone_power: 0..15`** (aliases `signal:`, `redstone:`) — emits redstone power on both standard and 3D Geo blocks (and can be overridden live via `set redstone power of block`)."
    },
    example: {
      ru: `namespace facility

# Один define создаёт 4 блока: concrete_tile, concrete_tile_slab, concrete_tile_stairs, concrete_tile_vertical_slab!
define block concrete_tile:
	name: "Армированная плитка"
	hardness: 3.0
	resistance: 8.0
	sound: stone
	forms: slab, stairs, vertical_slab

# Блок с кастомными ID дочерних форм (как в ресурспаке/моде)
define block white_block:
	name: "Белый блок"
	sound: stone
	forms: slab=white_slab, stairs=white_stairs

# Тонкая настенная кнопка с точным хитбоксом и отдачей сигнала редстоуна 15
define block wall_sensor:
	name: "Сенсорная панель"
	sound: metal
	facing: horizontal
	full: false
	redstone_power: 15
	hitbox: "5 4 14 11 12 16"`,
      en: `namespace facility

# One define registers 4 blocks: concrete_tile, concrete_tile_slab, concrete_tile_stairs, concrete_tile_vertical_slab!
define block concrete_tile:
	name: "Reinforced Tile"
	hardness: 3.0
	resistance: 8.0
	sound: stone
	forms: slab, stairs, vertical_slab

# Custom variant IDs matching existing resourcepack models
define block white_block:
	name: "White Block"
	sound: stone
	forms: slab=white_slab, stairs=white_stairs

# Wall sensor with an exact 0..16 hitbox (auto-rotated by facing) and redstone output 15
define block wall_sensor:
	name: "Touch Sensor Panel"
	sound: metal
	facing: horizontal
	full: false
	redstone_power: 15
	hitbox: "5 4 14 11 12 16"`
    },
    since: "1.2.0", related: ["struct-define-block", "struct-dynamic-blocks", "eff-block-camouflage-redstone"]
  },
  {
    id: "struct-dynamic-blocks", category: "structures",
    name: {
      ru: "Динамические блоки-хамелеоны (dynamic: true)",
      en: "Dynamic Chameleon / Mimic Blocks (dynamic: true)"
    },
    syntax: [
      "define block <id>:\n\tdynamic: true\n\tdynamic_click: creative | op | all | none\n\tdynamic_faces: true | false\n\tdynamic_split: true | false\n\tdynamic_replace: false | true\n\tbase_texture: \"minecraft:block/glass\"\n\tforms: slab, stairs, vertical_slab, pane, slope"
    ],
    desc: {
      ru: "Универсальные строительные блоки-хамелеоны (`dynamic: true`, синонимы `mimic:`, `chameleon:`), которые на лету натягивают текстуры **любого ванильного, модового или кастомного блока** прямо на свою 3D-форму (`cube`, `slab`, `stairs`, `vertical_slab`, `pane`, `slope`, любой составной `hitbox:` или кастомную JSON-модель `model:`) с сохранением Ambient Occlusion, правильных слоёв рендера (`solid`/`cutout`/`translucent` по граням и половинам!) и отсечки граней!\n• **Управление в мире**\n  — **Обычный ПКМ с любым блоком в руке** — автоматически натягивает текстуру выбранного блока на все незакрашенные грани и пустые половины блока/модели (со звуком его установки).\n  — **Ctrl + ПКМ с любым блоком в руке** — натягивает текстуру **только на конкретную наведённую грань целиком** (`dynamic_faces: true` по умолчанию).\n  — **Alt + ПКМ с любым блоком в руке** — **делит грань пополам по горизонтали** (низ/верх на стенах, север/юг на верху/низу) и красит наведённую половину (`dynamic_split: true` по умолчанию; при удержании `Alt` на грани светится рамка выбранной половины!).\n  — **Alt + Ctrl + ПКМ с любым блоком в руке** — **делит грань пополам по вертикали** (лево/право) и красит наведённую половину (работает даже на кастомных 3D JSON-моделях с точным разрезом полигонов!).\n  — **Shift + колёсико мыши** (с v1.5.9) — наведитесь на окрашенную грань и прокрутите колёсико на одно деление, чтобы повернуть рисунок на 90° для всех игроков на сервере (работает и на 45°-клиньях). Прокрутка в другую сторону поворачивает его обратно. На разделённой грани поворачиваются текстуры обеих половин. Нужны `dynamic_faces: true` и доступ по `dynamic_click`. Поворот работает и при `dynamic_replace: false`. Руку можно оставить пустой или держать предмет. Выбранный слот и ориентация блока сохраняются.\n  — **Защита от переодевания (`dynamic_replace: false` по умолчанию)** — если на блоке, грани или выбранной половине уже есть текстура, клик другим блоком **не перезаписывает её** (при обычном ПКМ по полностью закрашенному блоку можно спокойно ставить рядом новые блоки!). Укажите `dynamic_replace: true`, если нужна свободная перекраска.\n  — **Обычный Shift + ПКМ** не перехватывается (можно свободно ставить блоки вприсядку); **Shift + Ctrl + ПКМ пустой рукой** — сброс одной грани целиком; **Shift + Alt + ПКМ пустой рукой** — сброс только одной наведённой половины.\n  — **Средняя кнопка мыши (Pick Block / СКМ)** в Креативе копирует предмет со всеми осями (`BlockStateTag`: `facing`, `part`), поворотом (`ScRoll`), поворотами текстур (`ScTextureTurns`) и всеми гранями/половинами (`ScFace0..5`, `ScSplit0..5`, `ScFaceB0..5`) в `BlockEntityTag` — копия ставится ровно в той же ориентации независимо от направления взгляда и синхронизируется всем игрокам!\n• **`dynamic_click:`** — кто может менять текстуру руками: `creative` (по умолчанию — Креатив или OP), `op` (только операторы), `all` (все игроки в Выживании), `none` (только через `.sc`-скрипты!).",
      en: "Universal builder chameleon blocks (`dynamic: true`, aliases `mimic:`, `chameleon:`) that dynamically bake textures of **any vanilla, modded, or ScriptCraft block** directly onto their 3D shape (`cube`, `slab`, `stairs`, `vertical_slab`, `pane`, `slope`, any custom multi-box `hitbox:`, or custom JSON `model:`) with full Ambient Occlusion, mixed per-face/per-half render layers (`solid`/`cutout`/`translucent`), and face culling!\n• **In-World Builder Controls**\n  — **Plain Right-click holding any block** — automatically applies the held block's textures to all untextured faces and remaining empty halves of split faces.\n  — **Ctrl + Right-click holding any block** — applies the held block's texture **only to the clicked face as a whole** (`dynamic_faces: true` by default).\n  — **Alt + Right-click holding any block** — **splits the clicked face in half horizontally** (bottom/top on walls, north/south on up/down) and paints only the aimed half (`dynamic_split: true` by default; holding `Alt` renders a glowing preview outline of the aimed half!).\n  — **Alt + Ctrl + Right-click holding any block** — **splits the clicked face in half vertically** (left/right) and paints only the aimed half (works on custom 3D JSON models too via exact quad clipping!).\n  — **Shift + mouse wheel** (since v1.5.9) — aim at a painted face and scroll one notch to rotate its texture by 90° synced to all players (including 45-degree wedge faces). Scroll the other way to reverse the turn. On a split face, the textures on both halves rotate together. Requires `dynamic_faces: true` and permission via `dynamic_click`. Works with `dynamic_replace: false`, with an item in hand or empty-handed. Your hotbar selection and block orientation stay the same.\n  — **Overwrite Lock (`dynamic_replace: false` by default)** — once a block, face, or half already has a texture, clicking with another block **will not overwrite it** (plain RMB against a fully textured block lets you place adjacent blocks normally!). Set `dynamic_replace: true` to allow unrestricted retexturing.\n  — **Plain Shift + Right-click** is not intercepted (so you can sneak-place blocks freely); **Shift + Ctrl + Right-click with an empty hand** — resets the clicked face; **Shift + Alt + Right-click with an empty hand** — resets only the aimed half.\n  — **Pick Block (Middle-click)** in Creative preserves all orientation axes (`BlockStateTag`: `facing`, `part`), `ScRoll`, `ScTextureTurns`, and whole-block, per-face, and split-half (`ScFace0..5`, `ScSplit0..5`, `ScFaceB0..5`) textures in `BlockEntityTag` — placing in the exact copied orientation regardless of look direction and syncing to all players!\n• **`dynamic_click:`** — controls who can paint textures by clicking: `creative` (default — Creative or OP), `op` (operators only), `all` (all survival players), or `none` (script-only control!)."
    },
    example: {
      ru: `namespace architect

# Полный набор строительных блоков-хамелеонов из 2 define:
# ПКМ — авто-текстура | Ctrl+ПКМ — грань | Alt+ПКМ — низ/верх грани | Alt+Ctrl+ПКМ — лево/право | перезапись запрещена
# Нанесите текстуру досок на грань. Удерживая Shift, прокрутите колёсико на один шаг, чтобы повернуть доски на 90°.
define block frame_block:
	name: "&eКаркасный блок-хамелеон"
	hardness: 1.5
	resistance: 8.0
	sound: stone
	render: cutout
	full: false
	block_light: true
	base_texture: "minecraft:block/glass"
	dynamic: true
	dynamic_click: creative
	dynamic_faces: true
	dynamic_split: true
	dynamic_replace: false
	forms: slab=frame_slab, stairs=frame_stairs, vertical_slab=frame_vslab, slope=frame_slope`,
      en: `namespace architect

# Complete set of builder chameleon shapes:
# RMB auto-textures | Ctrl+RMB whole face | Alt+RMB horizontal half | Alt+Ctrl+RMB vertical half | overwrite locked
# Paint one face with planks and use Shift + mouse wheel to rotate the grain by 90°.
define block frame_block:
	name: "&eChameleon Frame Block"
	hardness: 1.5
	resistance: 8.0
	sound: stone
	render: cutout
	full: false
	block_light: true
	base_texture: "minecraft:block/glass"
	dynamic: true
	dynamic_click: creative
	dynamic_faces: true
	dynamic_split: true
	dynamic_replace: false
	forms: slab=frame_slab, stairs=frame_stairs, vertical_slab=frame_vslab, slope=frame_slope`
    },
    since: "1.2.0", related: ["eff-block-camouflage-redstone", "expr-block-camouflage-redstone", "struct-block-forms-shapes"]
  },
  {
    id: "eff-block-camouflage-redstone", category: "effects",
    name: {
      ru: "Глобальное управление камуфляжем блоков и редстоун-сигналом",
      en: "Global Block Camouflage & Redstone Signal Control"
    },
    syntax: [
      "set camouflage|mimic|disguise|texture of targeted block [face <north|south|east|west|up|down|0..5> [bottom|top|left|right]] to <block> [face <0..5>]",
      "set camouflage|mimic|disguise|texture of block at <X Y Z | location> [face <dir> [bottom|top|left|right]] to <block> [face <0..5>]",
      "disguise <targeted block | block at X Y Z | block at location> as <block> [face <0..5>]",
      "reset|clear camouflage|mimic|disguise|texture of <targeted block | block at X Y Z | block at location> [face <dir> [bottom|top|left|right]]",
      "set redstone [power|signal] of <targeted block | block at X Y Z | block at location> to <0..15>",
      "reset|clear redstone [power|signal] of <targeted block | block at X Y Z | block at location>",
      "set collision of <targeted block | block at X Y Z | block at location> to <true|false>",
      "reset|clear collision of <targeted block | block at X Y Z | block at location>"
    ],
    desc: {
      ru: "Позволяет глобально управлять динамическими блоками-хамелеонами (целиком, по отдельным граням и по 2 половинам грани!), коллизией и редстоун-сигналом любых блоков ScriptCraft прямо из `.sc`-скриптов — для секретных проходов, голографических полов, реактивной брони бункеров, кейпадов, открываемых 3D-дверей и кодовых замков:\n• **`set camouflage|texture ... to <блок>`** — мгновенно маскирует весь динамический блок (и обновляет чанк у всех игроков поблизости без перестановки блока и с сохранением его формы ступенек/плиты/модели!).\n• **`set camouflage|texture ... face <north|south|east|west|up|down|0..5> [bottom|top|left|right] to <блок>`** (**v1.5.6**) — накладывает текстуру блока-донора **только на указанную грань** или **только на её половину** (`bottom`/`top` — горизонтальное деление, `left`/`right` — вертикальное деление), не затрагивая остальные стороны!\n• **`reset camouflage|texture ... [face <dir> [bottom|top|left|right]]`** — снимает маскировку целиком, только с указанной грани или с её половины.\n• **`set redstone power ... to <0..15>`** — включает или меняет силу редстоун-сигнала у конкретного блока на координатах (активируя соседние двери, поршни, лампы и редстоун-пыль), а `reset redstone power` возвращает значение `redstone_power:` из `define block`.\n• **`set collision ... to <true|false>`** — включает или отключает твёрдую коллизию блока на лету (удобно для Geo-дверей и ворот с `hitbox: auto`: при открытии анимации отключаем коллизию, при закрытии включаем), а `reset collision` возвращает настройку из `define block`.",
      en: "Programmatically control dynamic chameleon blocks (whole-block, individual faces, or split 2-half faces!), collision solidity, and per-position redstone output from `.sc` scripts — ideal for secret passages, holographic floors, lockdown bunkers, keypads, animated 3D doors, and puzzle rooms:\n• **`set camouflage|texture ... to <block>`** — disguises the entire dynamic block on the fly (updating chunk meshes for all nearby players while keeping its exact slab/stairs/slope/custom model state).\n• **`set camouflage|texture ... face <north|south|east|west|up|down|0..5> [bottom|top|left|right] to <block>`** (**v1.5.6**) — applies the donor block's texture **only to the specified face** or **only to one half of that face** (`bottom`/`top` for horizontal split, `left`/`right` for vertical split) without altering other sides!\n• **`reset camouflage|texture ... [face <dir> [bottom|top|left|right]]`** — clears the whole disguise, a single face, or a single half back to `base_texture`.\n• **`set redstone power ... to <0..15>`** — sets dynamic redstone signal output at that block position and notifies adjacent doors, lamps, pistons, and dust immediately; `reset redstone power` restores the `define block` default.\n• **`set collision ... to <true|false>`** — toggles solid block collision at runtime (ideal for animated Geo doors with `hitbox: auto`), while `reset collision` restores the `define block` default."
    },
    example: {
      ru: `# Пример 1: Электронный кейпад — подаёт сигнал редстоуна 15 на 3 секунды по ключ-карте!
on right click:
	if "%block%" is "unionmc_scprp:key_pad_level_3":
		cancel event
		if player is holding tripwire_hook:
			set {-pad_loc} to location(%x%, %y%, %z%, player's world)
			set redstone power of block at {-pad_loc} to 15
			play sound block.note_block.bit at {-pad_loc} with volume 1.0 pitch 1.8
			send action bar "&a✔ Доступ разрешён — гермодверь открыта!" to player
			wait 60 ticks
			reset redstone power of block at {-pad_loc}
		else:
			play sound block.note_block.bass to player with volume 1.0 pitch 0.6
			send action bar "&c✖ Требуется ключ-карта 3 уровня!" to player

# Пример 2: «Жезл Архитектора» — копирует блок по ЛКМ и красит хамелеоны по ПКМ
on left click:
	if player is holding blaze_rod:
		cancel event
		set {brush::%player%} to "%block%"
		send action bar "&eКисть скопирована: &f%{brush::%player%}%" to player

on right click:
	if player is holding blaze_rod:
		if {brush::%player%} is set:
			cancel event
			set camouflage of targeted block to {brush::%player%}
			spawn particle end_rod at location of targeted block count 6 speed 0.02

# Пример 3: Адаптивная маскировка бункера (перекрашивает стену 5x3 под камень или бетон по команде)
command /lockdown <text>:
	permission: 2
	loop 5 times:
		set {-bx} to 100 + loop-number
		loop 3 times:
			set {-by} to 64 + loop-number
			set {-wall} to location({-bx}, {-by}, 200, player's world)
			if arg-1 is "seal":
				set camouflage of block at {-wall} to "minecraft:iron_block"
			else if arg-1 is "stealth":
				set camouflage of block at {-wall} to "minecraft:stone_bricks"
			else:
				reset camouflage of block at {-wall}
	send "&bРежим маскировки бункера переключён на: &f%arg-1%" to player`,
      en: `# Example 1: Electronic Keypad — outputs redstone power 15 for 3 seconds with a keycard!
on right click:
	if "%block%" is "unionmc_scprp:key_pad_level_3":
		cancel event
		if player is holding tripwire_hook:
			set {-pad_loc} to location(%x%, %y%, %z%, player's world)
			set redstone power of block at {-pad_loc} to 15
			play sound block.note_block.bit at {-pad_loc} with volume 1.0 pitch 1.8
			send action bar "&a✔ Access granted — blast door unlocked!" to player
			wait 60 ticks
			reset redstone power of block at {-pad_loc}
		else:
			play sound block.note_block.bass to player with volume 1.0 pitch 0.6
			send action bar "&c✖ Level 3 keycard required!" to player

# Example 2: "Architect Wand" — samples any block on Left-Click, paints chameleon blocks on Right-Click
on left click:
	if player is holding blaze_rod:
		cancel event
		set {brush::%player%} to "%block%"
		send action bar "&eSampled brush: &f%{brush::%player%}%" to player

on right click:
	if player is holding blaze_rod:
		if {brush::%player%} is set:
			cancel event
			set camouflage of targeted block to {brush::%player%}
			spawn particle end_rod at location of targeted block count 6 speed 0.02

# Example 3: Adaptive Bunker Wall — switches a 5x3 chameleon wall between iron, stone bricks, or glass
command /lockdown <text>:
	permission: 2
	loop 5 times:
		set {-bx} to 100 + loop-number
		loop 3 times:
			set {-by} to 64 + loop-number
			set {-wall} to location({-bx}, {-by}, 200, player's world)
			if arg-1 is "seal":
				set camouflage of block at {-wall} to "minecraft:iron_block"
			else if arg-1 is "stealth":
				set camouflage of block at {-wall} to "minecraft:stone_bricks"
			else:
				reset camouflage of block at {-wall}
	send "&bBunker camouflage mode switched to: &f%arg-1%" to player`
    },
    since: "1.2.0", related: ["struct-dynamic-blocks", "expr-block-camouflage-redstone", "struct-block-forms-shapes"]
  },
  {
    id: "expr-block-camouflage-redstone", category: "expressions",
    name: {
      ru: "Камуфляж и редстоун-сигнал блока (camouflage / redstone power of block)",
      en: "Block Camouflage & Redstone Signal Expressions"
    },
    syntax: [
      "camouflage|mimic|disguise of targeted block",
      "camouflage|mimic|disguise of block at <location>",
      "redstone [power|signal] of targeted block",
      "redstone [power|signal] of block at <location>"
    ],
    desc: {
      ru: "• `camouflage of ...` — возвращает ID блока, под который сейчас замаскирован динамический блок (например `\"minecraft:oak_planks\"`), либо `\"none\"`, если камуфляж не установлен.\n• `redstone power of ...` — возвращает текущую силу редстоун-сигнала блока (`0`–`15`).",
      en: "• `camouflage of ...` — returns the logical block ID currently disguising a dynamic chameleon block (e.g. `\"minecraft:oak_planks\"`), or `\"none\"` if undisguised.\n• `redstone power of ...` — returns the block's current redstone signal strength (`0`–`15`)."
    },
    example: {
      ru: `command /inspectblock:
	set {-camo} to camouflage of targeted block
	set {-sig} to redstone power of targeted block
	send "&7Блок: &f%targeted block% &8| &7Камуфляж: &e%{-camo}% &8| &7Сигнал: &c%{-sig}%" to player`,
      en: `command /inspectblock:
	set {-camo} to camouflage of targeted block
	set {-sig} to redstone power of targeted block
	send "&7Block: &f%targeted block% &8| &7Camouflage: &e%{-camo}% &8| &7Signal: &c%{-sig}%" to player`
    },
    since: "1.2.0", related: ["struct-dynamic-blocks", "eff-block-camouflage-redstone", "expr-targeted-block"]
  },
  {
    id: "eff-block-properties", category: "effects",
    name: {
      ru: "Свойства блоков и NBT (facing, powered, open, roll, toggle, rotate)",
      en: "Block Properties & NBT Effects (facing, powered, open, roll, toggle, rotate)"
    },
    syntax: [
      "set facing|direction of <targeted block | loop-block | event-block | block at X Y Z | location> to <north|south|east|west|up|down>",
      "set loop-block's|event-block's|targeted block's facing|powered|lit|open|... to <value>",
      "set powered|lit|open|waterlogged|half|face|axis|part|roll of <block | location> to <value>",
      "set property|state <\"name\"> of <block | location> to <value>",
      "set properties|state of <block | location> to <\"k=v,...\">",
      "toggle [property <\"name\"> of] <targeted block | loop-block | event-block | block at ...>",
      "rotate <targeted block | loop-block | event-block | block at ...>",
      "set|merge block nbt of <targeted block | loop-block | event-block | block at ...> to <\"{...}\">"
    ],
    desc: {
      ru: "Изменяет любые свойства состояний и BlockEntity NBT у **любых** блоков (ванильных рычагов, дверей, печей, ламп, модовых блоков, JSON-моделей и 3D Geo-блоков, включая авто-перестановку многоблочных коллайдеров). Работает с `targeted block`, `loop-block`, `event-block`, `clicked block`, `location of loop-block`, `block at <loc>` и притяжательной записью (`set loop-block's facing to north`):\n• **`set facing of ... to south`** — поворачивает блок в нужную сторону (`north`, `south`, `east`, `west`, `up`, `down`, либо выражение вроде `facing of player`).\n• **`set powered|lit|open|waterlogged|half|face|axis|part|roll of ... to ...`** и **`set property \"...\" of ... to ...`** — меняет любое свойство состояния блока (или `roll` 0..3 для поворота по оси).\n• **`toggle ...`** — автоматически переключает дверь/люк (`open`), рычаг/кнопку (`powered`), лампу/печь (`lit`) или конкретное свойство `toggle property \"...\"`.\n• **`rotate ...`** — поворачивает блок на 90° по часовой стрелке (`facing` или `roll`).\n• **`set|merge block nbt of ... to \"{...}\"`** — записывает или дополняет NBT у BlockEntity (таблички, сундуки, командные блоки, ScriptBlockEntity).",
      en: "Reads or modifies blockstate properties and BlockEntity NBT on **any** block (vanilla levers, doors, furnaces, lamps, modded blocks, JSON models, and 3D Geo blocks, automatically updating multi-block colliders). Supports `targeted block`, `loop-block`, `event-block`, `clicked block`, `location of loop-block`, `block at <loc>`, and possessive syntax (`set loop-block's facing to north`):\n• **`set facing of ... to south`** — sets the block's direction (`north`, `south`, `east`, `west`, `up`, `down`, or an expression like `facing of player`).\n• **`set powered|lit|open|waterlogged|half|face|axis|part|roll of ... to ...`** and **`set property \"...\" of ... to ...`** — modifies any blockstate property (or `roll` 0..3 axis rotation).\n• **`toggle ...`** — toggles doors/trapdoors (`open`), levers/buttons (`powered`), lamps/furnaces (`lit`), or a specific `toggle property \"...\"`.\n• **`rotate ...`** — rotates the block 90° clockwise (`facing` or `roll`).\n• **`set|merge block nbt of ... to \"{...}\"`** — sets or merges BlockEntity NBT (signs, chests, command blocks, ScriptBlockEntity)."
    },
    example: {
      ru: `command /doorctrl:
	set facing of targeted block to south
	toggle targeted block
	loop blocks in radius 3 of player:
		set facing of loop-block to facing of player
	set powered of block at 10 65 10 to true
	merge block nbt of targeted block to "{Lock:\"key_3\"}"`,
      en: `command /doorctrl:
	set facing of targeted block to south
	toggle targeted block
	loop blocks in radius 3 of player:
		set facing of loop-block to facing of player
	set powered of block at 10 65 10 to true
	merge block nbt of targeted block to "{Lock:\"key_3\"}"`
    },
    since: "1.2.2", related: ["eff-set-block", "cond-block-properties", "expr-block-properties"]
  },
  {
    id: "cond-block-properties", category: "conditions",
    name: {
      ru: "Проверка свойств блока (is powered, open, facing, has property)",
      en: "Block Property Conditions (is powered, open, facing, has property)"
    },
    syntax: [
      "<targeted block | loop-block | event-block | block at location> is [not] powered|lit|open|waterlogged|solid",
      "<targeted block | loop-block | event-block | block at location> has [no] property|state <\"name\">",
      "facing of <targeted block | loop-block | event-block | block at location> is [not] <\"north\"|\"south\"|...>",
      "property|state <\"name\"> of <targeted block | loop-block | event-block | block at location> is [not] <value>"
    ],
    desc: {
      ru: "Проверяет состояние любого блока (`targeted block`, `loop-block`, `event-block`, `clicked block`, `block at <loc>`): включён ли рычаг/кнопка (`is powered`), горит ли лампа/печь (`is lit`), открыта ли дверь (`is open`), затоплен ли блок (`is waterlogged`), твёрдая ли коллизия (`is solid`), куда смотрит блок (`facing of ...`, `loop-block's facing`) и наличие/значение любого свойства (`has property`, `property \"...\" of ...`).",
      en: "Checks blockstate properties on any block (`targeted block`, `loop-block`, `event-block`, `clicked block`, `block at <loc>`): whether a lever/button `is powered`, a furnace/lamp `is lit`, a door `is open`, `is waterlogged`, `is solid`, its `facing` (`facing of ...`, `loop-block's facing`), and whether a property exists or matches a value (`has property`, `property \"...\" of ...`)."
    },
    example: {
      ru: `on right click:
	if targeted block is powered:
		send "&aРычаг включён!" to player
	if facing of targeted block is "north":
		set facing of targeted block to east
	loop blocks in radius 3 of player:
		if loop-block is open:
			toggle loop-block`,
      en: `on right click:
	if targeted block is powered:
		send "&aThe lever is ON!" to player
	if facing of targeted block is "north":
		set facing of targeted block to east
	loop blocks in radius 3 of player:
		if loop-block is open:
			toggle loop-block`
    },
    since: "1.2.2", related: ["eff-block-properties", "expr-block-properties"]
  },
  {
    id: "expr-block-properties", category: "expressions",
    name: {
      ru: "Чтение свойств блока (facing / roll / property / properties of block)",
      en: "Block Property Expressions (facing / roll / property / properties of block)"
    },
    syntax: [
      "facing|direction of <targeted block | loop-block | event-block | location of loop-block | block at location>",
      "loop-block's|event-block's|targeted block's facing|direction|roll|properties|state|location|x|y|z|world|nbt|parent block|parent location",
      "parent block|location of <targeted block | loop-block | event-block | block at location>",
      "roll of <targeted block | loop-block | event-block | block at location>",
      "property|state <\"name\"> of <targeted block | loop-block | event-block | block at location>",
      "properties|state of <targeted block | loop-block | event-block | block at location>"
    ],
    desc: {
      ru: "Возвращает текущее значение свойства блока (поддерживаются `targeted block`, `loop-block`, `location of loop-block`, `event-block`, `clicked block`, `block at <loc>` и притяжательная форма `loop-block's facing`): направление (`facing of ...` → `north`/`south`...), поворот по оси (`roll of ...` → `0`..`3`), конкретное свойство (`property \"powered\" of ...`) или все свойства строкой (`properties of ...` → `facing=north,powered=true`). Также доступны `x/y/z/world/biome/light/nbt of loop-block`.",
      en: "Returns blockstate property values (supports `targeted block`, `loop-block`, `location of loop-block`, `event-block`, `clicked block`, `block at <loc>`, and possessive `loop-block's facing`): facing direction (`facing of ...` → `north`/`south`...), axis roll (`roll of ...` → `0`..`3`), a named property (`property \"powered\" of ...`), or all properties (`properties of ...` → `facing=north,powered=true`). Also supports `x/y/z/world/biome/light/nbt of loop-block`."
    },
    example: {
      ru: `command /binfo:
	set {-f} to facing of targeted block
	set {-all} to properties of targeted block
	send "&7Facing: &e%{-f}% &8| &7Props: &f%{-all}%" to player
	loop blocks in radius 2 of player:
		if facing of loop-block is north:
			send "&e%loop-block% (%loop-x%, %loop-y%, %loop-z%) смотрит на север" to player`,
      en: `command /binfo:
	set {-f} to facing of targeted block
	set {-all} to properties of targeted block
	send "&7Facing: &e%{-f}% &8| &7Props: &f%{-all}%" to player
	loop blocks in radius 2 of player:
		if facing of loop-block is north:
			send "&e%loop-block% (%loop-x%, %loop-y%, %loop-z%) faces north" to player`
    },
    since: "1.2.2", related: ["eff-block-properties", "cond-block-properties", "expr-geo-collider-parent"]
  },
  {
    id: "struct-consumables-drinks", category: "structures",
    name: {
      ru: "Напитки, возврат пустой тары, длительность и эффекты еды (type: drink / food)",
      en: "Drinks, Empty Containers, Use Duration & Consumable Effects (type: drink / food)"
    },
    syntax: [
      "define item <id>:\n\ttype: drink | food\n\tnutrition: <0..20>\n\tsaturation: <0..2>\n\talways_eat: true|false\n\tuse_duration: <ticks>\n\treturn_item: \"<ns:empty_item>\"\n\tcooldown: <ticks>\n\theal: <hp>\n\teffects: \"<effect seconds amplifier>, ...\""
    ],
    desc: {
      ru: "Расширенная система напитков, сухпайков, консервов и медикаментов в `define item`:\n• **`type: drink`** (синонимы `beverage`, `potion`) — включает ванильную анимацию питья (`UseAnim.DRINK`), звуки глотков без частиц крошек и по умолчанию разрешает пить при полной сытости (`always_eat: true`).\n• **`use_duration:`** (синонимы `eat_ticks:`, `drink_ticks:`) — точное время употребления в тиках (`15` — быстрый перекус/конфета, `32` — стандарт, `40` — плотное блюдо или банка газировки).\n• **`return_item:`** (синонимы `container:`, `remainder:`) — предмет-тара, возвращаемый игроку после употребления (пустая банка, деревянная миска, стеклянный пузырёк). Если в слоте был 1 предмет — заменяет его прямо в руке; если стак — кладёт в инвентарь или роняет под ноги.\n• **`cooldown:`** — кулдаун предмета в тиках с белым ванильным индикатором перезарядки на иконке.\n• **`heal:`** — мгновенно исцеляет указанное число полусердец (`4` = 2 сердца).\n• **`effects:`** — список эффектов зелий через `,` или `;` в формате `\"<эффект> <секунды> [уровень 0..] [шанс%]\"` (например `\"speed 20 1, regeneration 6 0\"`).",
      en: "Expanded drinks, rations, canned food, and medical consumables in `define item`:\n• **`type: drink`** (aliases `beverage`, `potion`) — uses `UseAnim.DRINK` with drinking sounds (no food crumb particles) and defaults to `always_eat: true`.\n• **`use_duration:`** (aliases `eat_ticks:`, `drink_ticks:`) — exact consumption time in ticks (`15` quick candy, `32` vanilla default, `40` soda can or bowl meal).\n• **`return_item:`** (aliases `container:`, `remainder:`) — empty container returned after eating/drinking (empty soda can, bowl, bottle). Replaces a single stack in-hand or adds to inventory.\n• **`cooldown:`** — post-use item cooldown in ticks (renders vanilla cooldown overlay).\n• **`heal:`** — restores instant health points (`4` = 2 hearts).\n• **`effects:`** — comma/semicolon-separated potion effects formatted as `\"<effect> <seconds> [amplifier 0..] [chance%]\"` (e.g. `\"speed 20 1, regeneration 6 0\"`)."
    },
    example: {
      ru: `namespace unionmc_scprp

define item can_coca_empty:
	name: "Пустая банка из-под Колы"
	stack_size: 64

# Напиток с анимацией питья 2 секунды (40 тиков), бодрящим ускорением и возвратом пустой банки!
define item can_coca:
	name: "&cБанка «Кока»"
	type: drink
	stack_size: 1
	nutrition: 4
	saturation: 0.4
	use_duration: 40
	return_item: "unionmc_scprp:can_coca_empty"
	effects: "speed 15 0"

# Горячий обед в тарелке (возвращает пустую миску и лечит 2 сердца)
define item bowl_stew:
	name: "Армейское рагу"
	type: food
	stack_size: 1
	nutrition: 8
	saturation: 0.8
	use_duration: 40
	heal: 4
	cooldown: 40
	return_item: "minecraft:bowl"`,
      en: `namespace unionmc_scprp

define item can_coca_empty:
	name: "Empty Cola Can"
	stack_size: 64

# Soda drink taking 40 ticks (2s), granting Speed I, and returning the empty can!
define item can_coca:
	name: "&cCola Can"
	type: drink
	stack_size: 1
	nutrition: 4
	saturation: 0.4
	use_duration: 40
	return_item: "unionmc_scprp:can_coca_empty"
	effects: "speed 15 0"

# Hot bowl meal returning an empty bowl, healing 2 hearts, with a 2-second cooldown
define item bowl_stew:
	name: "Field Ration Stew"
	type: food
	stack_size: 1
	nutrition: 8
	saturation: 0.8
	use_duration: 40
	heal: 4
	cooldown: 40
	return_item: "minecraft:bowl"`
    },
    since: "1.2.0", related: ["struct-define-item", "event-consume", "struct-item-hold"]
  },
  {
    id: "struct-spawn-eggs", category: "structures",
    name: {
      ru: "Яйца призыва (type: spawn_egg) и авто-яйца в define entity",
      en: "Spawn Eggs (type: spawn_egg) & Auto Mob Eggs in define entity"
    },
    syntax: [
      "define entity <id>:\n\tspawn_egg: true | \"<#PRIMARY #SPOTS>\"\n\tspawn_egg_name: \"<custom name>\"",
      "define item <egg_id>:\n\ttype: spawn_egg\n\tspawn_entity: \"<ns:entity_id>\"\n\tegg_colors: \"<#PRIMARY #SPOTS>\""
    ],
    desc: {
      ru: "Два удобных способа создания двухцветных яиц призыва (с автоматической моделью `template_spawn_egg` и динамической 2-слойной покраской `ItemColor` без единого текстурного файла!):\n• **Авто-создание прямо внутри `define entity`** — просто добавьте строку `spawn_egg: \"#0F172A #38BDF8\"` (или `spawn_egg: true`), и мод сам зарегистрирует предмет `<id>_spawn_egg` во вкладке ScriptCraft! Отдельный `define item` больше не нужен.\n• **Отдельный `type: spawn_egg` в `define item`** — подходит для создания яиц призыва любых ванильных или сторонних мобов Forge (`spawn_entity: \"minecraft:iron_golem\"` или `\"unionmc_scprp:scp_173\"`), включая установку моба в ванильный спавнер по ПКМ.",
      en: "Two clean ways to register custom two-tone mob spawn eggs (automatically using `template_spawn_egg` and live 2-layer `ItemColor` tinting with zero texture files needed):\n• **Auto-generation inside `define entity`** — simply add `spawn_egg: \"#0F172A #38BDF8\"` (or `spawn_egg: true`) to any 3D GeckoLib mob and `<id>_spawn_egg` is created automatically without writing a separate `define item`!\n• **Standalone `type: spawn_egg` in `define item`** — creates spawn eggs for any custom, vanilla, or modded Forge entity (`spawn_entity:`), including right-clicking Monster Spawners."
    },
    example: {
      ru: `namespace gecko

# 1. Авто-создание gecko:cyber_guardian_spawn_egg прямо из define entity!
define entity cyber_guardian:
	name: "&b&lКибер-Страж"
	ai: hostile
	model: "gecko:cyber_guardian"
	texture: "gecko:textures/entity/cyber_guardian.png"
	health: 120
	spawn_egg: "#0F172A #38BDF8"

# 2. Отдельное яйцо призыва для любого моба из модов или ванили
define item scp_173_spawn_egg:
	name: "SCP-173 (Яйцо призыва)"
	type: spawn_egg
	spawn_entity: "unionmc_scprp:scp_173"
	egg_colors: "#FFFF00 #996600"`,
      en: `namespace gecko

# 1. Auto-generates gecko:cyber_guardian_spawn_egg right from define entity!
define entity cyber_guardian:
	name: "&b&lCyber Guardian"
	ai: hostile
	model: "gecko:cyber_guardian"
	texture: "gecko:textures/entity/cyber_guardian.png"
	health: 120
	spawn_egg: "#0F172A #38BDF8"

# 2. Standalone spawn egg for any modded or vanilla entity
define item scp_173_spawn_egg:
	name: "SCP-173 Spawn Egg"
	type: spawn_egg
	spawn_entity: "unionmc_scprp:scp_173"
	egg_colors: "#FFFF00 #996600"`
    },
    since: "1.2.0", related: ["define-entity", "struct-define-item", "eff-geo-entity"]
  },
  {
    id: "struct-item-hold", category: "structures",
    name: {
      ru: "Зажатие ПКМ предметом: Ваниль + GeckoLib + PlayerAnimator и флаги вида",
      en: "RMB Item Hold: Vanilla + GeckoLib + PlayerAnimator & Perspective Flags"
    },
    syntax: [
      "define item <id>:\n\thold: true\n\tuse_animation: none | bow | crossbow | spyglass | spear | block | toot_horn | brush | eat | drink\n\tuse_duration: <ticks>\n\thold_geo_animation: \"<clip>\"\n\thold_geo_view: first_person | third_person | all\n\thold_player_animation: \"<ns:emote>\"\n\thold_player_view: third_person | first_person | all\n\trelease_geo_animation: \"<clip>\"\n\trelease_player_animation: \"<ns:emote>\""
    ],
    desc: {
      ru: "Позволяет любому обычному или 3D-предмету переходить в режим удержания при зажатии ПКМ (`hold: true`) и **одновременно комбинировать сразу несколько систем анимации с раздельными флагами перспективы**:\n• **Ванильная поза (`use_animation:`)** — `bow` (натяжение двумя руками), `spyglass` (поднесение к глазу — рация/бинокль/планшет), `block` (щит), `spear` (замах), `crossbow`, `toot_horn`, `brush`, `none` (без ванильного наклона руки, чтобы не мешать кастомной 3D-анимации!).\n• **Двойной режим 1-го и 3-го лица (GeckoLib + PlayerAnimator одновременно!)**: например, сам игрок видит плавную 3D-анимацию оружия/планшета от первого лица (`hold_geo_animation: \"aim\"` + `hold_geo_view: first_person`), а все остальные игроки со стороны видят красивую стойку рук и корпуса через **PlayerAnimator** (`hold_player_animation: \"gecko:rifle_aim\"` + `hold_player_view: third_person`) — или наоборот (`hold_player_view: first_person` / `all`)!\n• **Авто-отпускание (`release_*`)**: при отпускании ПКМ цикл удержания автоматически останавливается и (если задано) проигрывается клип выстрела/уборки (`release_geo_animation:` / `release_player_animation:`).",
      en: "Enables continuous right-click hold (`hold: true`) on any 2D or 3D item and lets you **combine Vanilla poses, GeckoLib item animations, and PlayerAnimator body animations simultaneously with independent perspective flags**:\n• **Vanilla Pose (`use_animation:`)** — `bow`, `spyglass` (radio/binoculars/tablet), `block` (riot shield), `spear`, `crossbow`, `toot_horn`, `brush`, or `none` (clean hand transform for custom 3D animations).\n• **Simultaneous Split-Perspective (GeckoLib + PlayerAnimator)**: e.g. the holder sees a crisp 1st-person GeckoLib weapon/tablet animation (`hold_geo_animation: \"aim\"` + `hold_geo_view: first_person`) while nearby players see a full-body **PlayerAnimator** stance in 3rd-person (`hold_player_animation: \"gecko:rifle_aim\"` + `hold_player_view: third_person`), or `first_person` / `all`!\n• **Release Clips (`release_*`)**: releasing RMB automatically stops hold loops and optionally plays `release_geo_animation:` / `release_player_animation:`."
    },
    example: {
      ru: `namespace gecko

# 3D Плазменная винтовка: от 1-го лица играет GeckoLib "aim", а со стороны — PlayerAnimator "gecko:rifle_aim"!
define item plasma_rifle:
	name: "&bПлазменная винтовка МК-II"
	stack: 1
	model: "gecko:plasma_rifle"
	texture: "gecko:textures/item/plasma_rifle.png"
	animation: "gecko:plasma_rifle"
	idle_animation: "idle"
	hold: true
	hold_geo_animation: "aim"
	hold_geo_view: first_person
	hold_player_animation: "gecko:rifle_aim"
	hold_player_view: third_person
	release_geo_animation: "shoot"

# Обычный РП-предмет (рация): ванильное поднесение к лицу + жест руки PlayerAnimator для окружающих
define item tactical_radio:
	name: "&eТактическая рация"
	stack_size: 1
	hold: true
	use_animation: spyglass
	hold_player_animation: "gecko:npc_salute"
	hold_player_view: third_person`,
      en: `namespace gecko

# 3D Plasma Rifle: holder sees 1st-person GeckoLib "aim", others see 3rd-person PlayerAnimator "gecko:rifle_aim"!
define item plasma_rifle:
	name: "&bPlasma Rifle MK-II"
	stack: 1
	model: "gecko:plasma_rifle"
	texture: "gecko:textures/item/plasma_rifle.png"
	animation: "gecko:plasma_rifle"
	idle_animation: "idle"
	hold: true
	hold_geo_animation: "aim"
	hold_geo_view: first_person
	hold_player_animation: "gecko:rifle_aim"
	hold_player_view: third_person
	release_geo_animation: "shoot"

# Standard RP Radio: vanilla spyglass raise + 3rd-person PlayerAnimator hand pose
define item tactical_radio:
	name: "&eTactical Radio"
	stack_size: 1
	hold: true
	use_animation: spyglass
	hold_player_animation: "gecko:npc_salute"
	hold_player_view: third_person`
    },
    since: "1.2.0", related: ["event-item-hold", "define-armor", "eff-player-animation", "eff-geo-item-block"]
  },
  {
    id: "event-item-hold", category: "events",
    name: {
      ru: "События зажатия, удержания и отпускания ПКМ предметом (on start/stop using)",
      en: "RMB Item Hold Start, Tick & Release Events (on start / using / stop using)"
    },
    syntax: [
      "on start using [\"<item>\"]:",
      "on using [\"<item>\"]:",
      "on stop using [\"<item>\"]:",
      "on release using [\"<item>\"]:"
    ],
    desc: {
      ru: "Серверные события жизненного цикла зажатия ПКМ предметом (работают для любых предметов с `hold: true`, луков, арбалетов, щитов, подзорных труб, еды и напитков):\n• **`on start using [\"<id>\"]`** (`on hold start`) — игрок нажал и начал удерживать ПКМ (`cancel event` запрещает начало использования). Доступны `%item%`, `%max_duration%`.\n• **`on using [\"<id>\"]`** (`on hold tick`) — срабатывает каждый тик, пока зажата ПКМ (`cancel event` прерывает удержание!). Доступны `%item%`, `%use_ticks%` (`use_ticks` — сколько тиков уже зажато), `%remaining_ticks%`.\n• **`on stop using [\"<id>\"]`** (`on release using`, `on hold stop`) — игрок отпустил ПКМ. Доступны `%item%` и `%use_ticks%` — идеально для заряжаемых выстрелов, наручников с прогресс-баром, медкитов, огнетушителей и огнемётов!",
      en: "Server-side lifecycle events for holding right-click with an item (works with `hold: true` items, bows, crossbows, shields, spyglasses, food, and drinks):\n• **`on start using [\"<id>\"]`** (`on hold start`) — fired when the player starts holding RMB (`cancel event` blocks usage). Provides `%item%`, `%max_duration%`.\n• **`on using [\"<id>\"]`** (`on hold tick`) — fired every tick while holding RMB (`cancel event` aborts holding). Provides `%item%`, `%use_ticks%` (ticks held so far), `%remaining_ticks%`.\n• **`on stop using [\"<id>\"]`** (`on release using`, `on hold stop`) — fired when RMB is released. Provides `%item%` and `%use_ticks%` — ideal for charged weapons, handcuffing progress bars, medkits, and flamethrowers!"
    },
    example: {
      ru: `# Пример 1: Наручники — нужно удерживать ПКМ 3 секунды (60 тиков), глядя на игрока вблизи!
on using "unionmc_scprp:hand_cuffs":
	if targeted player is not set:
		send action bar "&cНаведите прицел на нарушителя!" to player
		cancel event
		stop
	if %use_ticks% is 20:
		send action bar "&eЗаковывание... &f[■■■□□□□□□]" to player
	if %use_ticks% is 40:
		send action bar "&eЗаковывание... &f[■■■■■■□□□]" to player
	if %use_ticks% is 60:
		play sound item.armor.equip_chain at player with volume 1.0 pitch 1.2
		send action bar "&a✔ Игрок %targeted player% закован в наручники!" to player
		cancel event

# Пример 2: Заряжаемый выстрел плазменной винтовки при отпускании ПКМ
on stop using "gecko:plasma_rifle":
	if %use_ticks% >= 15:
		play sound gecko:plasma_shot at player with volume 1.0 pitch 0.9
		send action bar "&b⚡ Сверхмощный заряженный выстрел! (%use_ticks% тиков)" to player`,
      en: `# Example 1: Handcuffs — hold RMB for 3 seconds (60 ticks) while aiming at a nearby player!
on using "unionmc_scprp:hand_cuffs":
	if targeted player is not set:
		send action bar "&cKeep your crosshair on the suspect!" to player
		cancel event
		stop
	if %use_ticks% is 20:
		send action bar "&eRestraining... &f[■■■□□□□□□]" to player
	if %use_ticks% is 40:
		send action bar "&eRestraining... &f[■■■■■■□□□]" to player
	if %use_ticks% is 60:
		play sound item.armor.equip_chain at player with volume 1.0 pitch 1.2
		send action bar "&a✔ %targeted player% has been handcuffed!" to player
		cancel event

# Example 2: Charged Plasma Rifle shot when releasing RMB
on stop using "gecko:plasma_rifle":
	if %use_ticks% >= 15:
		play sound gecko:plasma_shot at player with volume 1.0 pitch 0.9
		send action bar "&b⚡ Overcharged plasma blast! (%use_ticks% ticks)" to player`
    },
    since: "1.2.0", related: ["struct-item-hold", "event-consume", "event-right-click"]
  },
  {
    id: "struct-creative-tabs", category: "structures",
    name: {
      ru: "Свои вкладки креатива (define tab / tab: / директива tab)",
      en: "Custom Creative Tabs (define tab / tab: / file-level tab)"
    },
    syntax: [
      "define tab <id>:\n\tname: \"<title>\"\n\ticon: \"<item_id>\"\n\tsearch: true|false",
      "tab <tab_id>     (file-level default, like namespace)",
      "define block|item|armor <id>:\n\ttab: \"<tab_id | building_blocks | combat | none>\"",
      "define entity <id>:\n\tspawn_egg: \"<#HEX1 #HEX2>\"\n\ttab: \"<tab_id>\""
    ],
    desc: {
      ru: "Пустые вкладки ScriptCraft не занимают место на странице. Можно создавать любое число собственных вкладок творческого режима и раскладывать по ним обычные и 3D Geo-блоки (включая их `forms:`), 2D/3D-предметы, броню и яйца призыва (в т.ч. авто-яйца `define entity`):\n• **`define tab <id>:`** (`define creative_tab <id>:`) — задаёт заголовок (`name:`, поддерживает `&`-цвета и меняется на лету при `/sc reload`), иконку (`icon:` — любой скрипт-предмет/блок или ванильный ID; если не указано, берётся первый предмет этой вкладки) и необязательную строку поиска (`search: true`).\n• **Директива `tab <id>` на уровне файла** (без отступа, как `namespace`) — автоматически отправляет все следующие `define block`, `define item`, `define armor` и `spawn_egg` в этом файле в указанную вкладку (если вкладка ещё не объявлена через `define tab`, она создастся автоматически!).\n• **Свойство `tab:` внутри конкретного `define`** — переопределяет вкладку для одного предмета/блока/яйца. Поддерживаются как свои вкладки (`scp_blocks`), так и ванильные (`building_blocks`, `colored_blocks`, `natural_blocks`, `functional_blocks`, `redstone_blocks`, `tools_and_utilities`, `combat`, `food_and_drinks`, `ingredients`, `spawn_eggs`), `default` (общая вкладка ScriptCraft) или `none` (скрыть из вкладок).\n*Примечание:* вкладки креатива создаются, обновляются и удаляются динамически прямо во время игры — при `/sc reload` и подключении к серверу перезапуск клиента больше не требуется.",
      en: "Empty ScriptCraft tabs take no space on the page. Create custom Creative Mode inventory tabs and organize standard & 3D Geo blocks (including `forms:`), 2D/3D items, armor, and spawn eggs (including auto-generated `define entity` eggs):\n• **`define tab <id>:`** (`define creative_tab <id>:`) — sets the display title (`name:`, supports `&` color codes and updates live on `/sc reload`), icon (`icon:` — any scripted or vanilla item ID; defaults to the first item in that tab), and an optional search bar (`search: true`).\n• **File-level `tab <id>` directive** (unindented, just like `namespace`) — assigns every subsequent `define block`, `define item`, `define armor`, and `spawn_egg` in that file to the specified tab (even auto-creating the tab if no `define tab` was written!).\n• **Per-define `tab:` property** — overrides the tab for a single item, block, or entity spawn egg. Accepts custom tab IDs (`scp_blocks`), vanilla tabs (`building_blocks`, `colored_blocks`, `natural_blocks`, `functional_blocks`, `redstone_blocks`, `tools_and_utilities`, `combat`, `food_and_drinks`, `ingredients`, `spawn_eggs`), `default` (ScriptCraft's default tab), or `none` (hide from creative tabs).\n*Note:* creative tabs are created, updated, and removed dynamically at runtime — no client restart is required on `/sc reload` or server join."
    },
    example: {
      ru: `namespace unionmc_scprp

# 1. Объявляем свои вкладки с иконками, цветными названиями и поиском
define tab scp_blocks:
	name: "&bSCP: Блоки и декор"
	icon: "unionmc_scprp:white_block"
	search: true

define tab scp_weapons:
	name: "&cSCP: Оружие и экипировка"
	icon: "unionmc_scprp:flamethrower"

# 2. Глобально для всех следующих define в этом файле (как namespace!)
tab scp_blocks

define block white_block:
	name: "Белый блок"
	forms: slab=white_slab, stairs=white_stairs   # все формы тоже попадут в scp_blocks!

# 3. Переопределение вкладки точечно у конкретного предмета или 3D-оружия
define item flamethrower:
	name: "Огнемёт"
	model: "unionmc_scprp:geo/flamethrower.geo.json"
	texture: "unionmc_scprp:textures/item/flamethrower.png"
	tab: scp_weapons

# 4. Отправка авто-яйца призыва 3D-моба в ванильную вкладку spawn_eggs
define entity cyber_guardian:
	name: "&bКибер-Страж"
	model: "gecko:cyber_guardian"
	texture: "gecko:textures/entity/cyber_guardian.png"
	spawn_egg: "#0F172A #38BDF8"
	tab: spawn_eggs`,
      en: `namespace unionmc_scprp

# 1. Define custom creative tabs with icons, colored titles, and optional search bar
define tab scp_blocks:
	name: "&bSCP: Blocks & Decor"
	icon: "unionmc_scprp:white_block"
	search: true

define tab scp_weapons:
	name: "&cSCP: Weapons & Gear"
	icon: "unionmc_scprp:flamethrower"

# 2. File-level default tab for all following defines (works just like namespace!)
tab scp_blocks

define block white_block:
	name: "White Block"
	forms: slab=white_slab, stairs=white_stairs   # all child forms inherit scp_blocks!

# 3. Per-item tab override (works on 2D & 3D Geo items, blocks, and armor)
define item flamethrower:
	name: "Flamethrower"
	model: "unionmc_scprp:geo/flamethrower.geo.json"
	texture: "unionmc_scprp:textures/item/flamethrower.png"
	tab: scp_weapons

# 4. Route an auto-generated 3D mob spawn egg into the vanilla spawn_eggs tab
define entity cyber_guardian:
	name: "&bCyber Guardian"
	model: "gecko:cyber_guardian"
	texture: "gecko:textures/entity/cyber_guardian.png"
	spawn_egg: "#0F172A #38BDF8"
	tab: spawn_eggs`
    },
    since: "1.2.0", related: ["struct-namespace", "struct-define-block", "struct-define-item", "define-entity"]
  },
  {
    id: "struct-define-skin", category: "structures",
    name: {
      ru: "Пресеты кастомных скинов (define skin: HD, прозрачность, слои, свечение, плащи)",
      en: "Custom Skin Presets (define skin: HD, Alpha, Layers, Glow & Capes)"
    },
    syntax: [
      "define skin <id>:\n\tname: \"<display_name>\"\n\ttexture: \"<ns:textures/skins/file.png>\"   # or url: \"https://...\" | nick: \"<username>\"\n\tmodel: auto | steve | alex\n\ttranslucent: true | false\n\tglow: \"<ns:textures/skins/file_glow.png>\"\n\tcape: \"<ns:textures/capes/cape.png>\"\n\tlayers: \"<layer1.png>, <layer2.png>\"\n\tfps: <0..60>"
    ],
    desc: {
      ru: "Объявляет именованный пресет скина, который синхронизируется всем клиентам и доступен в эффектах `set skin`, у Fake NPC (`spawn npc ... skin \"<id>\"`), в виджете `player` в GUI/HUD и в выпадающем списке визуального редактора Студии:\n• **Источники**: `texture:` / `file:` (PNG из `scriptcraft/resources/assets/<ns>/...`), `url:` (прямая HTTP/HTTPS ссылка на PNG с кэшированием на диске) или `nick:` (ник игрока через Mojang API с авто-кэшем).\n• **Модель рук (`model:`)**: `steve` (`wide`, 4px), `alex` (`slim`, 3px) или `auto` (автоопределение по пикселям PNG или профилю).\n• **HD и полупрозрачность (`translucent: true`)**: без потери качества рендерит скины `128×128`, `256×256`, `512×512`, `1024×1024+`, конвертирует старые `2:1` скины и сохраняет полупрозрачный alpha-канал на обоих слоях модели (и на руке от 1-го лица!).\n• **Свечение (`glow:`), плащ (`cape:`), слои (`layers:`) и `fps:`**: `glow` рисует полнояркую маску глаз/визоров в темноте; `cape` меняет текстуру плаща и элитр; `layers` накладывает PNG-слои одежды поверх основы; `fps` включает покадровую анимацию для вертикальной ленты кадров.",
      en: "Declares a reusable skin preset synced to all clients and usable in `set skin`, Fake NPCs (`spawn npc ... skin \"<id>\"`), GUI/HUD `player` widgets, and the Studio Visual Editor picker:\n• **Sources**: `texture:` / `file:` (PNG inside `scriptcraft/resources/assets/<ns>/...`), `url:` (direct HTTP/HTTPS PNG link with SHA-256 disk caching), or `nick:` (Mojang profile lookup with local cache).\n• **Arm Model (`model:`)**: `steve` (`wide`, 4px), `alex` (`slim`, 3px), or `auto` (auto-detected from PNG alpha strip or profile metadata).\n• **HD & Alpha Translucency (`translucent: true`)**: renders `128×128`, `256×256`, `512×512`, `1024×1024+` skins natively, upgrades `2:1` legacy skins proportionally, and preserves semi-transparent alpha on both inner and outer layers (including the 1st-person hand!).\n• **Emissive `glow:`, `cape:`, `layers:` & `fps:`**: `glow` renders fullbright eyes/visors in darkness; `cape` textures both capes and elytras; `layers` composites outfit overlays; `fps` animates vertical sprite-sheet strips."
    },
    example: {
      ru: `namespace gecko

define skin mtf_commander:
	name: "Командир МТФ"
	texture: "gecko:textures/skins/commander.png"
	model: steve
	glow: "gecko:textures/skins/commander_glow.png"
	cape: "gecko:textures/capes/scriptcraft_cape.png"

define skin phantom_hd:
	name: "Фантом (128x128 HD + полупрозрачный)"
	texture: "gecko:textures/skins/phantom_agent.png"
	model: alex
	translucent: true`,
      en: `namespace gecko

define skin mtf_commander:
	name: "MTF Commander"
	texture: "gecko:textures/skins/commander.png"
	model: steve
	glow: "gecko:textures/skins/commander_glow.png"
	cape: "gecko:textures/capes/scriptcraft_cape.png"

define skin phantom_hd:
	name: "Phantom Agent (128x128 HD + Translucent)"
	texture: "gecko:textures/skins/phantom_agent.png"
	model: alex
	translucent: true`
    },
    since: "1.2.4", related: ["eff-player-skins", "expr-player-skin", "screen-entity-player"]
  },
  {
    id: "eff-player-skins", category: "effects",
    name: {
      ru: "Скины игроков и NPC: установка по файлу/ссылке/нику, слои одежды, HD, свечение и плащи",
      en: "Player & NPC Skins: File/URL/Nickname, Outfit Layers, HD, Glow & Capes"
    },
    syntax: [
      "set skin of <players> to <preset | file | url | nick | expr> [model auto|steve|alex] [translucent [true|false]] [glow <expr>] [cape <expr>] [layers <expr>] [fps <expr>]",
      "apply skin <expr> to <players> [steve | alex | auto]",
      "reset skin [of <players>]",
      "set skin model of <players> to <auto | steve | alex>",
      "set skin translucent of <players> to <true | false>",
      "set skin glow of <players> to <file | url>   |   reset skin glow [of <players>]",
      "set cape of <players> to <file | url | nick>   |   reset cape [of <players>]",
      "add skin layer <file | url> to <players>",
      "remove skin layer <file | url> from <players>   |   clear skin layers [of <players>]",
      "set skin of npc \"<id>\" to <expr> [steve|alex] [cape <expr>] [glow <expr>] [layers <expr>] [fps <expr>]"
    ],
    desc: {
      ru: "Управляет кастомными скинами игроков (с автоматическим сохранением после перезахода и рестарта сервера в `scriptcraft/skins.json` и мгновенной синхронизацией всем онлайн- и новым входящим игрокам, включая головы в Tab-листе и руку от 1-го лица) и фейковых NPC:\n• **Любой источник**: пресет `define skin`, файл из `scriptcraft/resources/`, прямая `https://` ссылка на PNG или никнейм игрока (`\"Notch\"`, `skin of targeted player`). Работает даже на оффлайн-серверах без подписи Mojang!\n• **Многослойные РП-костюмы (`add skin layer`)**: накладывает прозрачные PNG-слои униформы, бронежилета, халата учёного или следов боя прямо поверх собственного скина игрока — у каждого игрока остаётся его уникальное лицо и причёска!\n• **HD, прозрачность, свечение и плащи**: поддерживаются HD-разрешения до `2048×2048`, полупрозрачные текстуры (`translucent`), полнояркие маски свечения в темноте (`set skin glow`) и кастомные плащи + элитры (`set cape`).",
      en: "Controls custom skins on players (persisted across reconnects and server restarts in `scriptcraft/skins.json` and synced automatically to all online and newly joining players, including Tab-list heads and 1st-person hands) and Fake NPCs:\n• **Any Source**: `define skin` preset ID, `scriptcraft/resources/` PNG path, direct `https://` PNG URL, or player nickname (`\"Notch\"`, `skin of targeted player`). Works on both online-mode and offline-mode servers without Mojang signature limits!\n• **Layered RP Outfits (`add skin layer`)**: composites transparent uniform, tactical vest, lab coat, or battle-damage PNGs directly on top of each player's own base skin so players keep their unique face and hair!\n• **HD, Alpha, Emissive Glow & Capes**: supports HD skins up to `2048×2048`, full alpha blending (`translucent`), fullbright emissive overlays (`set skin glow`), and custom capes + elytras (`set cape`)."
    },
    example: {
      ru: `# 1. Установить пресет, файл из ресурсов, ссылку или ник
set skin of player to "gecko:mtf_commander"
set skin of player to "https://example.com/skins/cyborg_256.png" model alex translucent glow "gecko:textures/skins/commander_glow.png"
set skin of player to "Notch" model steve

# 2. Надеть тактический жилет поверх собственного скина игрока (сохранив его лицо!)
add skin layer "gecko:textures/skins/tac_vest_layer.png" to player
set cape of player to "gecko:textures/capes/scriptcraft_cape.png"

# 3. Скопировать скин игрока в прицеле (механика маскировки / мимика)
if targeted player is set:
	set skin of player to skin of targeted player

# 4. Полный сброс к родному скину игрока
reset skin of player`,
      en: `# 1. Apply a preset, resource file, direct URL, or player nickname
set skin of player to "gecko:mtf_commander"
set skin of player to "https://example.com/skins/cyborg_256.png" model alex translucent glow "gecko:textures/skins/commander_glow.png"
set skin of player to "Notch" model steve

# 2. Layer an RP tactical vest over the player's own skin (keeping their face & hair!)
add skin layer "gecko:textures/skins/tac_vest_layer.png" to player
set cape of player to "gecko:textures/capes/scriptcraft_cape.png"

# 3. Copy the skin of the targeted player (spy / mimic disguise)
if targeted player is set:
	set skin of player to skin of targeted player

# 4. Reset back to the player's original skin
reset skin of player`
    },
    since: "1.2.4", related: ["struct-define-skin", "expr-player-skin", "screen-entity-player"]
  },
  {
    id: "expr-player-skin", category: "expressions",
    name: {
      ru: "Скин, модель рук, свечение и плащ игрока/NPC (skin / skin model / cape / skin glow)",
      en: "Player/NPC Skin, Arm Model, Glow & Cape (skin / skin model / cape / skin glow)"
    },
    syntax: [
      "skin of <player | npc>",
      "<player>'s skin",
      "skin model of <player | npc>",
      "skin glow of <player | npc>",
      "cape of <player | npc>"
    ],
    desc: {
      ru: "Возвращает параметры текущего скина игрока (включая оффлайн-игроков из `skins.json`) или Fake NPC:\n• `skin of <цель>` — источник активного кастомного скина (ID пресета, путь к файлу, URL или ник), а если кастомный скин не задан — собственный никнейм игрока (удобно для `set skin of player to skin of targeted player`).\n• `skin model of <цель>` — модель рук (`\"slim\"`, `\"wide\"` или `\"auto\"`).\n• `skin glow of <цель>` и `cape of <цель>` — текущая текстура свечения или плаща (либо пустая строка).",
      en: "Returns current skin properties of a player (including offline players stored in `skins.json`) or Fake NPC:\n• `skin of <target>` — active custom skin source (preset ID, resource path, URL, or nickname), or the player's own username when using their default skin (ideal for `set skin of player to skin of targeted player`).\n• `skin model of <target>` — arm style (`\"slim\"`, `\"wide\"`, or `\"auto\"`).\n• `skin glow of <target>` and `cape of <target>` — active emissive glow or cape source (or empty string)."
    },
    example: {
      ru: `command /whois:
	if targeted player is set:
		send "&7Скин: &b%skin of targeted player% &8(&f%skin model of targeted player%&8)" to player`,
      en: `command /whois:
	if targeted player is set:
		send "&7Skin: &b%skin of targeted player% &8(&f%skin model of targeted player%&8)" to player`
    },
    since: "1.2.4", related: ["eff-player-skins", "struct-define-skin", "screen-entity-player"]
  },
  {
    id: "cfg-command-override-priority", category: "config",
    name: {
      ru: "Приоритет замены ванильных/модовых команд (commandOverridePriority)",
      en: "Command Override Priority Over Vanilla/Modded Commands (commandOverridePriority)"
    },
    syntax: [
      "commandOverridePriority = \"high\" | \"low\""
    ],
    desc: {
      ru: "Определяет приоритет команд из скриптов (`command /имя:`) при совпадении имени с ванильной командой Minecraft или командой другого мода (например `/gamemode`, `/tp`, `/kill`, `/heal`):\n• `\"high\"` (**по умолчанию**) — команда от ScriptCraft имеет наивысший приоритет и **заменяет** ванильную/чужую команду как при старте сервера, так и на лету при `/sc reload`! Оригинальная ванильная команда при этом сохраняется в резерве под алиасом `/minecraft:<имя>` (например `/minecraft:gamemode`) и автоматически восстанавливается, если выключить скрипт через `/sc disable`.\n• `\"low\"` — приоритет остаётся у существующих ванильных и модовых команд (одноимённые команды не заменяются).",
      en: "Controls whether ScriptCraft script commands (`command /name:`) override existing vanilla or modded commands with the same name (such as `/gamemode`, `/tp`, `/kill`, `/heal`):\n• `\"high\"` (**default**) — ScriptCraft commands take top priority and **replace** conflicting vanilla/modded commands both at server startup and live on `/sc reload`! The original vanilla command remains callable via `/minecraft:<name>` (e.g. `/minecraft:gamemode`) and automatically restores if the script is disabled via `/sc disable`.\n• `\"low\"` — existing vanilla and modded commands keep priority and are not replaced."
    },
    example: {
      ru: `# В scriptcraft/config.toml (включено по умолчанию):
# [general]
#     commandOverridePriority = "high"

# Пример своей команды /gamemode в скрипте (заменяет ванильную!):
command /gamemode <text>:
	permission: server.gamemode
	if arg-1 is "1" or "c" or "creative":
		set gamemode of player to creative
		send "&aВаш режим изменён на &eТворческий&a!" to player
	else if arg-1 is "0" or "s" or "survival":
		set gamemode of player to survival
		send "&aВаш режим изменён на &eВыживание&a!" to player
	else if arg-1 is "2" or "a" or "adventure":
		set gamemode of player to adventure
		send "&aВаш режим изменён на &eПриключение&a!" to player
	else:
		send "&eИспользование: /gamemode <0|1|2|survival|creative|adventure>" to player`,
      en: `# In scriptcraft/config.toml (enabled by default):
# [general]
#     commandOverridePriority = "high"

# Example custom /gamemode script command (replaces vanilla /gamemode!):
command /gamemode <text>:
	permission: server.gamemode
	if arg-1 is "1" or "c" or "creative":
		set gamemode of player to creative
		send "&aYour game mode is now &eCreative&a!" to player
	else if arg-1 is "0" or "s" or "survival":
		set gamemode of player to survival
		send "&aYour game mode is now &eSurvival&a!" to player
	else if arg-1 is "2" or "a" or "adventure":
		set gamemode of player to adventure
		send "&aYour game mode is now &eAdventure&a!" to player
	else:
		send "&eUsage: /gamemode <0|1|2|survival|creative|adventure>" to player`
    },
    since: "1.2.4", related: ["struct-command", "eff-gamemode", "cmd-reload"]
  },
  {
    id: "screen-world-3d", category: "screen",
    name: {
      ru: "Мировые интерактивные 3D-экраны и Голограммы",
      en: "In-World Interactive 3D Screens & Holograms"
    },
    syntax: [
      "create world screen \"<screen_id>\" at <X Y Z | location | player> [facing <target|location|outward|north|south|east|west|up|down>] [yaw <deg>] [pitch <deg>] [size <W>x<H>] [resolution <RW>x<RH>] [distance <blocks>] [double_sided] [hologram [spin [speed]|billboard|vertical|off]] [clickable <auto|all|none|\"button,list,...\">] [click_sound \"<sound_id|none>\"] [enter_anim <anim>] [idle_anim <anim>] [exit_anim <anim>]:\n\t<box / text / button / toggle / slider / list / bar / image / slot ... [clickable|no_click] [click_sound \"<sound|none>\"]>",
      "create world screen \"<screen_id>\" in front of|behind <target> [distance <N>] [facing <target|outward>] [size <W>x<H>] [clickable \"...\"] [click_sound \"...\"] [hologram [spin [speed]|billboard|vertical]]:\n\t<elements ...>",
      "update world screen \"<screen_id>\":\n\t<elements ...>",
      "set text of world screen \"<screen_id>\" element \"<id>\" to <expr>",
      "set value of world screen \"<screen_id>\" element \"<id>\" to <expr>",
      "show|hide world screen \"<screen_id>\" element \"<id>\"",
      "value of world screen \"<screen_id>\" element \"<id>\"",
      "remove world screen \"<screen_id>\"   |   clear all world screens"
    ],
    desc: {
      ru: "Отрисовывает полноценные интерактивные GUI/NanoVG панели прямо в 3D-мире без блокировки мыши! Полностью поддерживаются в **Studio GUI/HUD Editor** (`+ 3D`, `GUI | HUD | 3D`, `⧉ Клон в 3D`, настройки голограммы, кликабельности и звука клика).\n• **Спавн перед игроком в 1 строку (v1.3.2):** `in front of <цель> [distance N] facing <цель>` (или `^^^vector(...)`) автоматически размещает экран прямо перед лицом игрока и разворачивает лицевой стороной к нему в любом направлении мира!\n• **Режим голограммы (v1.3.2):** `hologram spin [скорость]` (самовращение), `hologram billboard` (к камере по yaw+pitch), `hologram vertical` (к игроку только по горизонтали).\n• **Прокрутка списков колесом мыши и слайдером (v1.4.6):** наведите прицел на элемент `list` на 3D-экране — колёсико мыши плавно прокручивает список (не переключая слот хотбара!), а зажатие ЛКМ/ПКМ на правом слайдере списка позволяет перетаскивать ползунок прямо в 3D-мире!\n• **Фильтр кликабельности и звук клика (v1.4.6):** задайте глобально на экране `clickable \"button,list,toggle,slider\"` (`auto` / `all` / `none` / список типов через запятую) и `click_sound \"minecraft:ui.button.click\"` (или `\"none\"` для тишины), либо переопределите на любом отдельном элементе через `clickable`, `no_click` и `click_sound \"...\"`!",
      en: "Renders interactive GUI/NanoVG panels directly onto 3D planes in world space without locking player movement! Fully editable in the **Studio GUI/HUD Editor** (`+ 3D`, `GUI | HUD | 3D`, `⧉ Clone 3D`, hologram, click filter, and click sound controls).\n• **1-Line Spawn In Front of Player (v1.3.2):** `in front of <target> [distance N] facing <target>` (or `^^^vector(...)`) spawns the screen right in front of the player's eyes facing them in every compass direction!\n• **Hologram Mode (v1.3.2):** `hologram spin [speed]` (continuous rotation), `hologram billboard` (faces camera yaw+pitch), `hologram vertical` (horizontal yaw only).\n• **Mouse Wheel & Scrollbar Dragging in 3D Lists (v1.4.6):** aim at any `list` element on a 3D screen — scrolling the mouse wheel smoothly scrolls the list (without switching hotbar slots!), and holding LMB/RMB on the list's scrollbar drags it directly in 3D!\n• **Clickability Rules & Custom Click Sounds (v1.4.6):** configure screen-wide defaults with `clickable \"button,list,toggle,slider\"` (`auto` / `all` / `none` / comma-separated types) and `click_sound \"minecraft:ui.button.click\"` (or `\"none\"` for silent clicks), or override individual elements with `clickable`, `no_click`, and `click_sound \"...\"`!"
    },
    example: {
      ru: `# 1. 3D-терминал со скроллируемым списком, фильтром кликов и кастомным звуком (v1.4.6)
command /quick_panel:
	create world screen "panel_%player%" in front of player distance 1.6 facing player size 2.2x1.5 resolution 320x220 distance 6 clickable "button,list" click_sound "minecraft:block.note_block.hat":
		box at 0 0 size 300x200 anchor center color #DD0B1120 border #AA38BDF8 radius 12 design nanovg no_click
		text "&b&lТЕРМИНАЛ ДОСТУПА" at 0 16 anchor top align center shadow
		list from {sectors::*} at 0 42 size 260x96 anchor top row_height 22 id "sec_list"
		button "&aОткрыть ворота" at -60 -16 size 125x24 anchor bottom color #FF0284C7 design nanovg hover_anim shimmer click_sound "minecraft:block.lever.click" id "btn_open"
		button "&cЗакрыть" at 65 -16 size 95x24 anchor bottom color #FF991B1B design nanovg click_sound "none" id "btn_del"

# 2. Вращающаяся 3D-голограмма в центре зала
command /spawn_holo:
	create world screen "lobby_holo" in front of player distance 3.0 size 2.4x1.4 hologram spin 40 clickable none:
		box at 0 0 size 280x160 anchor center color #BB0F172A border #FF38BDF8 radius 12 design nanovg
		text "&e&l★ ДОБРО ПОЖАЛОВАТЬ ★" at 0 0 anchor center scale 1.3 shadow idle_anim float

on world screen click:
	if "%element%" is "btn_del":
		remove world screen "%screen%"`,
      en: `# 1. 3D terminal with scrollable list, clickable filter & custom click sounds (v1.4.6)
command /quick_panel:
	create world screen "panel_%player%" in front of player distance 1.6 facing player size 2.2x1.5 resolution 320x220 distance 6 clickable "button,list" click_sound "minecraft:block.note_block.hat":
		box at 0 0 size 300x200 anchor center color #DD0B1120 border #AA38BDF8 radius 12 design nanovg no_click
		text "&b&lACCESS TERMINAL" at 0 16 anchor top align center shadow
		list from {sectors::*} at 0 42 size 260x96 anchor top row_height 22 id "sec_list"
		button "&aOpen Gate" at -60 -16 size 125x24 anchor bottom color #FF0284C7 design nanovg hover_anim shimmer click_sound "minecraft:block.lever.click" id "btn_open"
		button "&cClose" at 65 -16 size 95x24 anchor bottom color #FF991B1B design nanovg click_sound "none" id "btn_del"

# 2. Self-spinning 3D hologram screen in the center of a hall
command /spawn_holo:
	create world screen "lobby_holo" in front of player distance 3.0 size 2.4x1.4 hologram spin 40 clickable none:
		box at 0 0 size 280x160 anchor center color #BB0F172A border #FF38BDF8 radius 12 design nanovg
		text "&e&l★ WELCOME ★" at 0 0 anchor center scale 1.3 shadow idle_anim float

on world screen click:
	if "%element%" is "btn_del":
		remove world screen "%screen%"`
    },
    since: "1.2.6", related: ["screen-world-pip-camera", "event-world-screen-click", "eff-open-screen", "expr-location", "cond-v126-checks"]
  },
  {
    id: "screen-world-pip-camera", category: "screen",
    name: {
      ru: "Живые мониторы, камеры и зеркала на 3D-экранах (PiP)",
      en: "Live Monitors, Cameras & Mirrors on 3D Screens (PiP)"
    },
    syntax: [
      "create world screen \"<id>\" at <X Y Z | location> [facing <dir|target>] [size <W>x<H>] camera at <X Y Z | location | npc \"<name>\" | player \"<name>\" | self> [yaw <deg>] [pitch <deg>] [looking at <X Y Z | npc \"<name>\" | player \"<name>\" | self>] [fov <25..130>] [fps <1..60>] [cam_res|res <W>x<H>] [filter <crt|nightvision|thermal|gray|none>] [cam_distance <blocks>] [label \"<text>\"][:]",
      "create world screen \"<id>\" at <X Y Z | location> [facing <dir|target>] [size <W>x<H>] mirror [offset|cam_offset <dx> <dy> <dz> | [camera] at|from <X Y Z | location | npc \"<name>\" | player \"<name>\" | self>] [yaw <deg>] [pitch <deg>] [looking at ...] [fov <25..130>] [fps <1..60>] [cam_res|res <W>x<H>] [filter <none|crt|nightvision|thermal|gray>] [cam_distance <blocks>] [label \"<text>\"][:]",
      "perspective|camera \"<el_id>\" [mode camera|mirror] from|at <X Y Z | {loc} | npc \"<name>\" | player \"<name>\" | self> [yaw <deg>] [pitch <deg>] [looking at <X Y Z | npc \"<name>\" | player \"<name>\" | self>] [fov <N>] [fps <1..60>] [res <W>x<H>] [filter <...>] [distance <blocks>] [label \"<text>\"] at <X> <Y> size <W>x<H> [layer <N>]",
      "mirror \"<el_id>\" [offset|cam_offset <dx> <dy> <dz> | from|cam <X Y Z | {loc} | npc \"<name>\" | player \"<name>\" | self>] [yaw <deg>] [pitch <deg>] [looking at ...] [fov <N>] [fps <1..60>] [res <W>x<H>] [filter <...>] [distance <blocks>] [label \"<text>\"] at <X> <Y> size <W>x<H> [layer <N>]",
      "set camera of world screen \"<id>\" [element \"<el_id>\"] to <X Y Z | location | npc \"<name>\" | player \"<name>\" | self> [yaw <deg>] [pitch <deg>] [looking at ...] [fov <N>] [fps <1..60>] [res <W>x<H>] [filter <...>] [label \"<text>\"]",
      "set mirror of world screen \"<id>\" [element \"<el_id>\"] [offset|cam_offset <dx> <dy> <dz> | [camera] at|from|to <X Y Z | location | ...>] [yaw <deg>] [pitch <deg>] [looking at ...] [fov <N>] [fps <1..60>] [res <W>x<H>] [filter <...>] [label \"<text>\"]"
    ],
    desc: {
      ru: "Рендерит живой 3D-вид мира прямо в текстуру мирового 3D-экрана (**Render-to-Texture / Picture-in-Picture** через внеэкранный FBO, **v1.5.6**, улучшено в **v1.5.7–1.5.8**)! Работает на ванильном Forge без дополнительных модов (включая Fast, Fancy и Fabulous графику).\n• **Два удобных способа создания:**\n  1. **Весь экран целиком** — добавьте `camera at ...` или `mirror` прямо в строку `create world screen` (двоеточие необязательно: без `:` создастся чистый монитор/зеркало, а с `:` можно наложить поверх живого видео кнопки, текст, рамки и HUD-элементы!).\n  2. **Мультиэкранный пост охраны** — ставьте несколько элементов `camera \"<id>\"` и `mirror \"<id>\"` внутри одного `create world screen` с произвольными `at X Y size WxH`.\n• **Физически точные плоские зеркала + явная позиция камеры зеркала (исправлено в v1.5.8):** через `CameraPiPMixin` устранено ванильное смещение высоты `+1.62` от `Camera.eyeHeight` игрока — виртуальный отражённый глаз (`C = E - 2·d·N`) и все CCTV-камеры теперь рендерятся строго из расчётной точки. По умолчанию `mirror` строит точную несимметричную пирамиду отсечения (**Off-Axis Perspective Frustum**) по 4 физическим углам зеркала (без искажений при любых пропорциях, с автоотсечением стены позади зеркала и поддержкой F5). Если зеркало встроено в нишу/раму или нужно сместить/вынести камеру вручную, добавьте прямо после `mirror`:\n  - `offset <dx> <dy> <dz>` (или `cam_offset <dx> <dy> <dz>`) — локальное смещение камеры относительно поверхности зеркала (`dx` вправо, `dy` вверх, `dz` вперёд из зеркала в сторону игрока, например `mirror offset 0 0 0.15`);\n  - `camera at <X Y Z | {loc}>` (или `mirror at <X Y Z | {loc}>`, `mirror from npc \"...\"`) + опционально `yaw <Y> pitch <P>` или `looking at ...` — размещает зеркальную камеру в конкретной мировой точке/локации (сохраняя горизонтальное зеркальное отражение!).\n• **Слежение за целями и камеры на NPC:** можно закрепить камеру на точке `X Y Z`, локации `{cam_loc}`, игроке или NPC (`from npc \"drone\"`), а также направить объектив на движущуюся цель (`looking at npc \"guard\"` / `looking at self`) — монитор будет плавно следить за ней в реальном времени.\n• **Видеофильтры (`filter`):** `none` (чистый цвет), `crt` (сканлайны в 1 draw call + бегущая полоса + уголки), `nightvision` (прибор ночного видения), `thermal` (тепловизор с перекрестием), `gray` (монохромный CCTV). Опция `label \"...\"` рисует сверху плашку с мигающим красным индикатором `● REC`.\n• **Переключение каналов в рантайме:** `set camera of world screen \"<id>\" [element \"<el>\"] to ...` и `set mirror of world screen \"<id>\" [offset ... | at ...]` мгновенно переключают точку обзора, смещение зеркала, фильтр и подпись по кнопке на самом 3D-мониторе!\n• **Глубокая оптимизация FPS и честные лимиты (v1.5.9):** захват выполняется строго ДО основного кадра (0 рекурсии: зеркала в зеркалах показывают тонированное стекло), до **2 FBO-рендеров за кадр**, без фоновых пересборок графа чанков (`LevelRendererPiPMixin`), реальный `fps` до **60** (`1..60`, по умолчанию `15`; снят искусственный потолок 12 FPS на месте!), реальное FBO-разрешение `cam_res`/`res` до **1024×1024** (`64..1024`, по умолчанию `256x160`), устойчивая высота камеры зеркала при приседании игрока (`Shift` не «приседает» камеру зеркала), отсечка за спиной и по `distance` (`4..64`, по умолчанию `32`) и автоочистка VRAM через 10 секунд. В Редакторе GUI/HUD/3D Studio CCTV и зеркало объединены в единый элемент **«Перспектива» (`perspective`)** с живым 3D-превью на холсте.",
      en: "Renders live 3D world feeds directly onto in-world 3D screens (**Render-to-Texture / Picture-in-Picture** via offscreen FBOs, **v1.5.6**, enhanced in **v1.5.7–1.5.9**)! Works on vanilla Forge with zero extra mods across Fast, Fancy, and Fabulous graphics.\n• **Two flexible ways to build:**\n  1. **Whole-screen monitor or mirror** — append `camera at ...` or `mirror` directly to `create world screen` (the `:` block is optional: omit `:` for a standalone monitor/mirror, or add `:` to layer interactive buttons, REC badges, and overlays on top of the live video! Both forms now appear in Studio's Feature Picker under 3D Screens).\n  2. **Multi-feed security desk** — place multiple `perspective` / `camera \"<id>\"` and `mirror \"<id>\"` elements inside a single `create world screen` with custom `at X Y size WxH` panels.\n• **Physically Accurate Planar Mirrors + Explicit Mirror Camera Placement (v1.5.8–1.5.9):** `CameraPiPMixin` eliminates the vanilla `+1.62`-block `Camera.eyeHeight` offset on both mirrors and CCTV cameras, and crouching (`Shift`) keeps the mirror's virtual camera steady so your character crouches naturally inside the reflection instead of dipping the mirror camera. By default, `mirror` builds an exact **Off-Axis Perspective Frustum** fitted to the mirror's 4 physical corners (distortion-free 1:1 proportions, automatic backing-wall near clipping, and full F5 support). When placing a mirror inside a recessed wall/frame or needing custom camera placement, append directly after `mirror`:\n  - `offset <dx> <dy> <dz>` (or `cam_offset <dx> <dy> <dz>`) — mirror-local camera offset (`dx` right, `dy` up, `dz` forward out of the mirror toward the viewer, e.g. `mirror offset 0 0 0.15`);\n  - `camera at <X Y Z | {loc}>` (or `mirror at <X Y Z | {loc}>`, `mirror from npc \"...\"`) plus optional `yaw <Y> pitch <P>` or `looking at ...` — places the mirror camera at an explicit world coordinate or location while keeping horizontal mirror reflection!\n• **Live Tracking & Bodycams:** anchor a camera to `X Y Z`, a `{loc}` variable, a player, or an NPC (`from npc \"drone\"`), and aim it dynamically at moving targets (`looking at npc \"guard\"` / `looking at self`) to track them smoothly in real time.\n• **Video Filters (`filter`):** `none` (full color), `crt` (single-draw-call batched scanlines, rolling bar & corner brackets), `nightvision` (green NVG), `thermal` (amber thermal crosshair), `gray` (monochrome CCTV). Adding `label \"...\"` renders a blinking red `● REC` status badge.\n• **Runtime Channel Switching:** call `set camera of world screen \"<id>\" [element \"<el>\"] to ...` or `set mirror of world screen \"<id>\" [offset ... | at ...] [fps ...] [res ...]` from a button click to switch feeds, mirror offsets, FPS, resolution, filters, or labels instantaneously!\n• **High-FPS & High-Res PiP Engine (v1.5.9):** captures cleanly before the main world frame (zero recursion — mirrors inside mirrors draw tinted glass), up to **2 FBO captures per frame** without background chunk-graph rebuilds (`LevelRendererPiPMixin`), honors real `fps` up to **60 FPS** (`1..60`, default `15`; removed the 12 FPS stationary mirror cap!), real FBO `cam_res`/`res` up to **1024x1024** (`64..1024`, default `256x160`), frustum & `distance` culling (`4..64`, default `32`), and automatic VRAM cleanup after 10 seconds idle. In Studio's GUI/HUD/3D Editor, CCTV and Mirror are unified as **Perspective (`perspective`)** with a live 3D canvas preview."
    },
    example: {
      ru: `# 1. Живое настенное зеркало (точное авто-отражение + смещение камеры от ниши или явная точка!)
command /mirror_here:
	create world screen "wall_mirror" in front of player distance 2.0 facing player size 2x2.6 mirror fov 75 fps 20 cam_res 256x320

# Зеркало со смещением камеры от плоскости (dx=вправо, dy=вверх, dz=вперёд из стены на 0.15 блока)
command /mirror_offset:
	create world screen "recessed_mirror" at targeted block facing player size 2x2.4 mirror offset 0 0 0.15 fov 75 fps 20 cam_res 256x320

# Зеркало с явной мировой точкой камеры (удобно для особых рам, витражей и портальных зеркал)
command /mirror_custom_cam:
	set {_cam} to location of player
	create world screen "portal_mirror" in front of player distance 2.5 facing player size 2.2x2.6 mirror camera at {_cam} fov 70 fps 20 cam_res 256x320

# 2. Интерактивный CCTV-монитор с переключением камер и зеркала прямо кнопками на экране
command /cctv_monitor:
	set {cctv_cam::1} to location of player
	create world screen "security_tv" in front of player distance 2.2 facing player size 3x2 resolution 360x240 camera at 0 72 0 yaw 45 pitch 20 fov 75 fps 15 cam_res 320x200 filter crt label "&fCAM-01 · КОРИДОР":
		button "&bКАМ 1" at 8 -8 anchor bottom_left size 66x18 color #CC0F172A border #FF38BDF8 design nanovg keep open id "btn_c1" layer 5
		button "&aПНВ 2" at 80 -8 anchor bottom_left size 66x18 color #CC0F172A border #FF4ADE80 design nanovg keep open id "btn_c2" layer 5
		button "&eЗеркало" at 152 -8 anchor bottom_left size 72x18 color #CC0F172A border #FFF59E0B design nanovg keep open id "btn_mir" layer 5
		button "&c✕" at -8 8 anchor top_right size 20x18 color #CC7F1D1D design nanovg id "btn_off" layer 5

on world screen click "security_tv":
	if "%element%" is "btn_c1":
		set camera of world screen "security_tv" to 0 72 0 yaw 45 pitch 20 filter crt label "&fCAM-01 · КОРИДОР"
	else if "%element%" is "btn_c2":
		set camera of world screen "security_tv" to 20 70 -15 looking at self fov 70 filter nightvision label "&aCAM-02 · СЛЕЖЕНИЕ"
	else if "%element%" is "btn_mir":
		set mirror of world screen "security_tv" offset 0 0 0.1 fov 75 fps 20 filter none label "&bЗЕРКАЛО"
	else if "%element%" is "btn_off":
		remove world screen "security_tv"

# 3. Пост охраны с несколькими живыми камерами и зеркалом на одном 3D-экране
command /security_desk:
	create world screen "desk_4cam" in front of player distance 2.5 facing player size 4x2.5 resolution 480x300:
		box at 0 0 anchor top_left size 480x300 color #EE070B14 border #FF38BDF8 radius 8 design nanovg layer 0
		text "&b&lПОСТ ОХРАНЫ · ВИДЕОНАБЛЮДЕНИЕ" at 0 8 anchor top align center shadow layer 2
		camera "cam1" from 10 70 20 yaw 0 pitch 20 fov 75 fps 12 res 224x124 filter crt label "CAM-01 ВХОД" at top_left 12 28 size 224x124 layer 1
		camera "cam2" from -15 70 20 looking at npc "guard" fov 70 fps 12 res 224x124 filter nightvision label "CAM-02 ОХРАНА" at top_left 244 28 size 224x124 layer 1
		camera "cam3" from 0 76 -25 yaw 180 pitch 30 fov 80 fps 10 res 224x124 filter thermal label "CAM-03 СКЛАД" at top_left 12 162 size 224x124 layer 1
		mirror "self_cam" offset 0 0 0.1 fov 75 fps 15 res 224x124 label "ЗЕРКАЛО" at top_left 244 162 size 224x124 layer 1`,
      en: `# 1. Standalone live wall mirror (exact planar reflection + optional camera offset or custom camera position!)
command /mirror_here:
	create world screen "wall_mirror" in front of player distance 2.0 facing player size 2x2.6 mirror fov 75 fps 20 cam_res 256x320

# Mirror with a local camera offset (dx=right, dy=up, dz=forward out of the wall by 0.15 blocks)
command /mirror_offset:
	create world screen "recessed_mirror" at targeted block facing player size 2x2.4 mirror offset 0 0 0.15 fov 75 fps 20 cam_res 256x320

# Mirror with an explicit world camera position (handy for recessed frames or portal-style mirrors)
command /mirror_custom_cam:
	set {_cam} to location of player
	create world screen "portal_mirror" in front of player distance 2.5 facing player size 2.2x2.6 mirror camera at {_cam} fov 70 fps 20 cam_res 256x320

# 2. Interactive CCTV monitor with live channel & mirror switching via on-screen buttons
command /cctv_monitor:
	set {cctv_cam::1} to location of player
	create world screen "security_tv" in front of player distance 2.2 facing player size 3x2 resolution 360x240 camera at 0 72 0 yaw 45 pitch 20 fov 75 fps 15 cam_res 320x200 filter crt label "&fCAM-01 · HALLWAY":
		button "&bCAM 1" at 8 -8 anchor bottom_left size 66x18 color #CC0F172A border #FF38BDF8 design nanovg keep open id "btn_c1" layer 5
		button "&aNVG 2" at 80 -8 anchor bottom_left size 66x18 color #CC0F172A border #FF4ADE80 design nanovg keep open id "btn_c2" layer 5
		button "&eMirror" at 152 -8 anchor bottom_left size 72x18 color #CC0F172A border #FFF59E0B design nanovg keep open id "btn_mir" layer 5
		button "&cX" at -8 8 anchor top_right size 20x18 color #CC7F1D1D design nanovg id "btn_off" layer 5

on world screen click "security_tv":
	if "%element%" is "btn_c1":
		set camera of world screen "security_tv" to 0 72 0 yaw 45 pitch 20 filter crt label "&fCAM-01 · HALLWAY"
	else if "%element%" is "btn_c2":
		set camera of world screen "security_tv" to 20 70 -15 looking at self fov 70 filter nightvision label "&aCAM-02 · TRACKING"
	else if "%element%" is "btn_mir":
		set mirror of world screen "security_tv" offset 0 0 0.1 fov 75 fps 20 filter none label "&bMIRROR"
	else if "%element%" is "btn_off":
		remove world screen "security_tv"

# 3. Multi-camera security desk with 3 live feeds + 1 mirror on a single 3D screen
command /security_desk:
	create world screen "desk_4cam" in front of player distance 2.5 facing player size 4x2.5 resolution 480x300:
		box at 0 0 anchor top_left size 480x300 color #EE070B14 border #FF38BDF8 radius 8 design nanovg layer 0
		text "&b&lSECURITY DESK · LIVE FEEDS" at 0 8 anchor top align center shadow layer 2
		camera "cam1" from 10 70 20 yaw 0 pitch 20 fov 75 fps 12 res 224x124 filter crt label "CAM-01 GATE" at top_left 12 28 size 224x124 layer 1
		camera "cam2" from -15 70 20 looking at npc "guard" fov 70 fps 12 res 224x124 filter nightvision label "CAM-02 GUARD" at top_left 244 28 size 224x124 layer 1
		camera "cam3" from 0 76 -25 yaw 180 pitch 30 fov 80 fps 10 res 224x124 filter thermal label "CAM-03 STORAGE" at top_left 12 162 size 224x124 layer 1
		mirror "self_cam" offset 0 0 0.1 fov 75 fps 15 res 224x124 label "MIRROR" at top_left 244 162 size 224x124 layer 1`
    },
    since: "1.5.6", related: ["screen-world-3d", "event-world-screen-click", "eff-camera-cutscene", "eff-npc"]
  },
  {
    id: "event-world-screen-click", category: "events",
    name: {
      ru: "Клик по мировому 3D-экрану (on world screen click)",
      en: "In-World 3D Screen Click (on world screen click)"
    },
    syntax: [
      "on world screen click:",
      "on world screen click \"<screen_id>\":",
      "on world screen click \"<screen_id>@<element_id>\":"
    ],
    desc: {
      ru: "Срабатывает, когда игрок наводит прицел на интерактивный элемент мирового 3D-экрана (`button`, `toggle`, `slider`, либо элемент с `run`) и нажимает ЛКМ или ПКМ в пределах `distance`.\n• Доступные плейсхолдеры: `%screen%` — ID мирового экрана, `%element%` — ID элемента, `%button%` — текст на кнопке/переключателе, `%x%`, `%y%`, `%z%` — мировые координаты экрана.",
      en: "Fires when a player aims at an interactive element on an in-world 3D screen (`button`, `toggle`, `slider`, or any element with `run`) and clicks LMB or RMB within `distance`.\n• Placeholders: `%screen%` — world screen ID, `%element%` — clicked element ID, `%button%` — label text, `%x%`, `%y%`, `%z%` — screen world coordinates."
    },
    example: {
      ru: `on world screen click "shop_board":
	if "%element%" is "buy_ammo":
		give player arrow 16
		send actionbar "&aКуплено 16 стрел на 3D-стенде!" to player`,
      en: `on world screen click "shop_board":
	if "%element%" is "buy_ammo":
		give player arrow 16
		send actionbar "&aPurchased 16 arrows from the 3D board!" to player`
    },
    since: "1.2.6", related: ["screen-world-3d", "event-gui-change"]
  },
  {
    id: "expr-local-vars", category: "expressions",
    name: {
      ru: "Истинные локальные переменные и списки вызова ({_var} и {_list::*})",
      en: "True Call-Scoped Local Variables & Lists ({_var} & {_list::*})"
    },
    syntax: [
      "set {_<name>} to <expression>",
      "add <value> to {_<list>::*}",
      "loop {_<list>::*}:",
      "size of {_<list>::*}   |   delete {_<name>}"
    ],
    desc: {
      ru: "Любая переменная или список, имя которых начинается с нижнего подчёркивания (`{_dmg}`, `{_pos}`, `{_targets::*}`), являются **истинно локальными для текущего вызова**:\n• **Полная изоляция**: живут строго внутри текущего запуска события, команды или кадра функции (`function`). Даже если 20 игроков одновременно стреляют с `wait 5 ticks` или функция вызывает саму себя рекурсивно, у каждого вызова свой независимый кадр `{_...}`!\n• **Нулевая нагрузка на диск**: никогда не попадают в глобальный `variables.json`, автоматически сохраняются при приостановке на `wait` и мгновенно освобождаются по завершении блока.",
      en: "Any variable or list whose name starts with an underscore (`{_dmg}`, `{_pos}`, `{_targets::*}`) is **strictly call-scoped**:\n• **Complete Isolation**: lives exclusively inside the current event execution, command run, or `function` stack frame. Even if 20 players trigger an event containing `wait 5 ticks` simultaneously or a function calls itself recursively, every invocation owns an independent `{_...}` frame!\n• **Zero Disk Overhead**: never touches `variables.json`, automatically survives `wait` continuations, and is garbage-collected as soon as the call finishes."
    },
    example: {
      ru: `function DelayedCombo(p: player, baseDmg: number):
	# {_total} изолирован внутри конкретного вызова функции даже через wait!
	set {_total} to baseDmg * 1.5
	send "&eПодготовка удара на %{_total}% ед..." to p
	wait 10 ticks
	send "&aУдар нанёс %{_total}% ед. урона!" to p`,
      en: `function DelayedCombo(p: player, baseDmg: number):
	# {_total} stays isolated to this exact call frame even across wait!
	set {_total} to baseDmg * 1.5
	send "&eCharging strike for %{_total}% dmg..." to p
	wait 10 ticks
	send "&aStrike dealt %{_total}% damage!" to p`
    },
    since: "1.2.6", related: ["eff-set-var", "struct-function", "struct-wait"]
  },
  {
    id: "eff-raycast", category: "effects",
    name: {
      ru: "Универсальный 3D Raycast и анатомический хитскан по костям (raycast)",
      en: "Universal 3D Raycast & Anatomical Hitbox Zone Detection (raycast)"
    },
    syntax: [
      "raycast [from <eye of <entity> | <entity> | <X Y Z> | <location>>] [direction <vector | yaw <Y> pitch <P>>] [distance <N>] [ignore blocks] [ignore entities] [include fluids] [pass_through \"glass,tall_grass\"]",
      "raycast hit entity   |   raycast hit location   |   raycast hit bone"
    ],
    desc: {
      ru: "Мгновенно выпускает точный 3D-луч для огнестрельного оружия, лазеров, крюков-кошек, магии и проверок прямой видимости:\n• **Плейсхолдеры результата**: `%ray_hit%` (`\"entity\"`, `\"block\"` или `\"none\"`), `%ray_x%`, `%ray_y%`, `%ray_z%`, `%ray_distance%`, `%ray_block%`, `%ray_face%` (грань рикошета: `up`, `down`, `north`...), `%ray_entity%`, `%ray_entity_uuid%`.\n• **Зоны тела (`%ray_bone%`)**: автоматически вычисляет анатомическую зону попадания по сущности или игроку — `\"head\"` (хэдшот!), `\"body\"`, `\"left_arm\"`, `\"right_arm\"` или `\"legs\"`.\n• **Цель `raycast hit entity` и точка `raycast hit location`**: сразу передавайте поражённую цель в любые эффекты (`damage raycast hit entity by {_dmg}`, `push raycast hit entity...`, `spawn particle ... at raycast hit location`).",
      en: "Fires an instant 3D raycast for hitscan firearms, lasers, grappling hooks, spells, and line-of-sight checks:\n• **Result Placeholders**: `%ray_hit%` (`\"entity\"`, `\"block\"`, or `\"none\"`), `%ray_x%`, `%ray_y%`, `%ray_z%`, `%ray_distance%`, `%ray_block%`, `%ray_face%` (hit surface normal: `up`, `down`, `north`...), `%ray_entity%`, `%ray_entity_uuid%`.\n• **Anatomical Hit Zones (`%ray_bone%`)**: automatically classifies where the ray struck the entity's bounding box — `\"head\"` (headshot!), `\"body\"`, `\"left_arm\"`, `\"right_arm\"`, or `\"legs\"`.\n• **Direct Target & Location**: use `raycast hit entity` and `raycast hit location` directly in any effect (`damage raycast hit entity by {_dmg}`, `spawn particle ... at raycast hit location`)."
    },
    example: {
      ru: `on left click:
	if held item of player is "gecko:pulse_carbine":
		cancel event
		raycast from eye of player distance 65 pass_through "glass,tall_grass"
		if raycast hit entity:
			set {_dmg} to 8
			if "%ray_bone%" is "head":
				set {_dmg} to 20
				hitmarker for player crit color #FF3366
			damage raycast hit entity by {_dmg}
			spawn particle electric_spark at raycast hit location count 12 speed 0.1`,
      en: `on left click:
	if held item of player is "gecko:pulse_carbine":
		cancel event
		raycast from eye of player distance 65 pass_through "glass,tall_grass"
		if raycast hit entity:
			set {_dmg} to 8
			if "%ray_bone%" is "head":
				set {_dmg} to 20
				hitmarker for player crit color #FF3366
			damage raycast hit entity by {_dmg}
			spawn particle electric_spark at raycast hit location count 12 speed 0.1`
    },
    since: "1.2.6", related: ["cond-v126-checks", "expr-local-vars", "hud-overlays-combat"]
  },
  {
    id: "eff-vehicles-mount", category: "effects",
    name: {
      ru: "Посадка на блоки/сущности с поворотом и плавным вращением + физика транспорта (sit / make ride / drive vehicle)",
      en: "Block/Entity Sitting with Facing & Smooth Rotation + Vehicle Physics (sit / make ride / drive vehicle)"
    },
    syntax: [
      "sit <player/entity> [on <clicked block | targeted block | event-block | loop-block | block at X Y Z | entity>] [offset <Y>] [facing block | opposite of block | north|south|east|west | <target> | <location>] [yaw <N>] [pitch <N>] [lock_rotation]",
      "make <player/entity> ride|sit [on] <entity | clicked block | targeted block | block at X Y Z> [offset <Y>] [facing ...] [yaw <N>] [lock_rotation]",
      "dismount <player/entity>   |   eject passengers of <entity>",
      "drive vehicle [of <player>] speed <maxSpeed> [turn_speed <deg>] [step_height <blocks>]",
      "vehicle of <player>   |   vehicle speed of <player>"
    ],
    desc: {
      ru: "Позволяет сажать игроков и мобов на любые сущности, 3D-машины (`define entity` с `ai: vehicle` и высотой кресла `mount_y: 0.38`) или прямо на любые блоки (стулья, диваны, ступени, кресла — невидимый носитель создаётся и безопасно удаляется автоматически!).\n• **Поворот при посадке и плавное вращение (v1.3.8):** поддерживаются `facing block` (автоматически читает `facing` блока стула/ступени), `facing opposite of block` (разворот на 180°), стороны света (`facing north/south/east/west`), `facing <цель/локация>`, явные `yaw <N>` и `pitch <N>`, а также `lock_rotation` (зафиксировать спину кресла). Тело сидящего игрока плавно следует за поворотом головы без ванильных рывков `yBodyRot`!\n• **`drive vehicle`**: встроенная аркадно-физическая модель автомобиля для события `on steer:` — плавный разгон и инерция, задний ход с естественной инверсией руля, торможение Пробелом, гравитация и заезд на ступени/плиты (`step_height`).\n• **`vehicle of player` и `vehicle speed of player`**: возвращают сущность транспорта и текущую скорость в блоках/сек.",
      en: "Mounts players or entities onto any entity, custom 3D vehicle (`define entity` with `ai: vehicle` and seat height `mount_y: 0.38`), or directly onto any block (chairs, sofas, stairs, seats — an invisible marker seat is spawned and safely cleaned up automatically!).\n• **Sit Facing & Smooth Rotation (v1.3.8):** supports `facing block` (reads the block's `facing` state automatically), `facing opposite of block` (+180° flip), cardinal directions (`facing north/south/east/west`), `facing <target/location>`, explicit `yaw <N>` / `pitch <N>`, and optional `lock_rotation`. Seated player body rotation interpolates smoothly behind head turns without vanilla `yBodyRot` snapping!\n• **`drive vehicle`**: built-in arcade car physics designed for `on steer:` — smooth acceleration & coasting inertia, reverse gear with natural steering inversion, Spacebar handbrake, gravity, and curb/slab climbing (`step_height`).\n• **`vehicle of player` & `vehicle speed of player`**: access the ridden vehicle entity and its speed in blocks/sec."
    },
    example: {
      ru: `# 1. Сесть на стул/ступеньку по ПКМ лицом по направлению блока (с плавным вращением)
on right click block:
	if "%clicked-block%" contains "stairs":
		if held item of player is "minecraft:air":
			sit player on clicked block offset 0.52 facing opposite of block

# 2. Вождение 3D-машины Cyber Rover с нитро на Пробел
on steer "gecko:cyber_rover":
	set {_spd} to 0.8
	if "%jump%" is "true":
		set {_spd} to 1.25
	drive vehicle of player speed {_spd} turn_speed 4.8 step_height 1.2`,
      en: `# 1. Sit on stairs/chair by right-clicking, facing the block direction with smooth turning
on right click block:
	if "%clicked-block%" contains "stairs":
		if held item of player is "minecraft:air":
			sit player on clicked block offset 0.52 facing opposite of block

# 2. Drive the 3D Cyber Rover car with Spacebar nitro boost
on steer "gecko:cyber_rover":
	set {_spd} to 0.8
	if "%jump%" is "true":
		set {_spd} to 1.25
	drive vehicle of player speed {_spd} turn_speed 4.8 step_height 1.2`
    },
    since: "1.3.8", related: ["event-steer-mount", "define-entity", "cond-v126-checks"]
  },
  {
    id: "event-steer-mount", category: "events",
    name: {
      ru: "Вождение транспорта WASD + Пробел и посадка/высадка (on steer / on mount / on dismount)",
      en: "Vehicle WASD + Space Steering & Mount/Dismount (on steer / on mount / on dismount)"
    },
    syntax: [
      "on steer [\"<vehicle_id>\"]:",
      "on mount [\"<vehicle_id>\"]:",
      "on dismount [\"<vehicle_id>\"]:"
    ],
    desc: {
      ru: "События полного контроля над транспортом, мехами, турелями и сиденьями:\n• **`on steer:`** — вызывается при нажатии клавиш движения сидя верхом: `%forward%` (`1.0` W, `-1.0` S), `%sideways%` (`1.0` A, `-1.0` D), `%jump%` (`true` при зажатом Пробеле), `%vehicle%` (ID транспорта), `%vehicle_uuid%`.\n• **`on mount:` и `on dismount:`** — посадка и высадка игрока (`cancel event` отменяет действие, например запрещая выходить из болида на ходу).",
      en: "Events for controlling cars, mechs, turrets, and seats:\n• **`on steer:`** — fires while riding with live input axes: `%forward%` (`1.0` W, `-1.0` S), `%sideways%` (`1.0` A, `-1.0` D), `%jump%` (`true` while holding Space), `%vehicle%` (vehicle ID), `%vehicle_uuid%`.\n• **`on mount:` & `on dismount:`** — triggered when mounting or dismounting (`cancel event` prevents entering or exiting)."
    },
    example: {
      ru: `on mount "gecko:cyber_rover":
	send actionbar "&bДвигатель запущен! [WASD] — управление, [SPACE] — нитро" to player

on dismount "gecko:cyber_rover":
	if vehicle speed of player > 8:
		cancel event
		send actionbar "&cСбавьте скорость перед выходом из машины!" to player`,
      en: `on mount "gecko:cyber_rover":
	send actionbar "&bEngine online! [WASD] Drive, [SPACE] Nitro" to player

on dismount "gecko:cyber_rover":
	if vehicle speed of player > 8:
		cancel event
		send actionbar "&cSlow down before exiting the vehicle!" to player`
    },
    since: "1.2.6", related: ["eff-vehicles-mount", "define-entity"]
  },
  {
    id: "eff-scale-hitbox-physics", category: "effects",
    name: {
      ru: "Масштаб (scale), раздельный визуал и хитбокс, дальность рук, гравитация и шаг",
      en: "Scale, Separate Visual Size & Hitbox, Reach, Gravity & Step Height"
    },
    syntax: [
      "set scale of <entity/players> to <N> [visual <V>] [hitbox <W>x<H>] [eye_height <E>]",
      "set visual scale of <entity/players> to <V>",
      "set hitbox of <entity/players> to <W>x<H> [eye_height <E>]",
      "reset scale of <entity/players>   |   reset hitbox of <entity/players>",
      "set reach of <players> to <blocks>   |   reset reach of <players>",
      "set gravity of <entity/players> to <N>   |   reset gravity of <entity/players>",
      "set step height of <entity/players> to <blocks>   |   reset step height of <entity/players>",
      "scale of <entity>   |   visual scale of <entity>   |   reach of <player>   |   gravity of <entity>"
    ],
    desc: {
      ru: "Управляет физическими габаритами и атрибутами игроков и любых сущностей с мгновенной синхронизацией на все клиенты:\n• **Общий или раздельный масштаб**: `set scale of player to 0.5` пропорционально уменьшает и 3D-модель, и хитбокс, и высоту глаз камеры (позволяя проходить в 1 блок!). А опции `visual <V>` и `hitbox <W>x<H>` позволяют задать **огромную визуальную модель босса (`visual 2.2`) при компактном хитбоксе (`hitbox 0.6x1.8`)**, чтобы игрок свободно проходил в двери!\n• **Физические атрибуты**: `set reach` меняет дальность ломания блоков и атаки, `set gravity` задаёт лунную гравитацию (`0.02`) или полную невесомость (`0`), а `set step height` позволяет зашагивать на целые блоки без прыжка.",
      en: "Controls physical dimensions and movement attributes of players and any entities, synced live to all clients:\n• **Unified or Independent Visual & Hitbox**: `set scale of player to 0.5` scales the 3D model, physical bounding box, and camera eye height together (walking through 1-block gaps!). Optional `visual <V>` and `hitbox <W>x<H>` decouple model rendering from collision — e.g. a **2.2x giant visual avatar (`visual 2.2`) with a normal `0.6x1.8` hitbox** that still fits through standard doors!\n• **Physics Attributes**: `set reach` modifies block & attack range, `set gravity` enables moon gravity (`0.02`) or zero-G (`0`), and `set step height` lets players walk straight up full blocks."
    },
    example: {
      ru: `# 1. Мини-лилипут 0.45x (проходит в щели высотой 1 блок!)
set scale of player to 0.45

# 2. Крупный визуал 2.2x, но стандартный хитбокс 0.6x1.8 для прохода в двери
set scale of player to 1.0 visual 2.2 hitbox 0.6x1.8 eye_height 1.62

# 3. Титан с дальностью рук 9 блоков и лунной гравитацией
set reach of player to 9
set gravity of player to 0.025
set step height of player to 1.5

# 4. Сброс всех модификаторов к норме
reset scale of player
reset reach of player
reset gravity of player
reset step height of player`,
      en: `# 1. Tiny 0.45x player (walks through 1-block tunnels!)
set scale of player to 0.45

# 2. Giant 2.2x visual model with standard 0.6x1.8 hitbox so doors still work
set scale of player to 1.0 visual 2.2 hitbox 0.6x1.8 eye_height 1.62

# 3. Titan reach (9 blocks), moon gravity, and 1.5-block auto-step
set reach of player to 9
set gravity of player to 0.025
set step height of player to 1.5

# 4. Restore defaults
reset scale of player
reset reach of player
reset gravity of player
reset step height of player`
    },
    since: "1.2.6", related: ["eff-vehicles-mount", "eff-raycast"]
  },
  {
    id: "eff-fill-schematics", category: "effects",
    name: {
      ru: "Массовая заливка/замена блоков (fill) и .nbt схематики (save / paste schematic)",
      en: "Bulk Block Fill/Replace (fill) & .nbt Schematics (save / paste schematic)"
    },
    syntax: [
      "fill from <X1 Y1 Z1 | loc1> to <X2 Y2 Z2 | loc2> [in world <world_name>] with <block> [replacing <filter_block>] [hollow | outline]",
      "save schematic \"<schematic_name>\" from <pos1> to <pos2> [in world <world_name>] [origin <pos | player>]",
      "paste schematic \"<schematic_name>\" at <pos | player> [in world <world_name>] [rotate 0|90|180|270] [mirror none|x|z] [ignore_air]"
    ],
    desc: {
      ru: "Высокопроизводительный движок регенерации арен, разрушаемости и процедурной генерации данжей из покомнатных заготовок:\n• **`fill`** — мгновенно заполняет до 2 000 000 блоков без пересчёта редстоун-соседей: поддерживает фильтр точечной замены `replacing <блок>` (например заменить только `lava` на `obsidian`), полые коробки `hollow` и каркасы `outline`.\n• **`save schematic` и `paste schematic`** — сохраняет постройки (включая кастомные блоки `define block` и NBT блок-сущностей!) в сжатые файлы `scriptcraft/schematics/<имя>.nbt` и вставляет их в любую точку с поворотом на `0`/`90`/`180`/`270` градусов, зеркалированием `mirror x|z` и флагом `ignore_air`.",
      en: "High-speed world editing and structure engine for arena resets, destructible stages, and procedural dungeon generation:\n• **`fill`** — updates up to 2,000,000 blocks cleanly using fast chunk flags: supports selective block replacement via `replacing <filter_block>` (e.g. turn all `lava` into `obsidian`), `hollow` shells, and `outline` wireframes.\n• **`save schematic` & `paste schematic`** — saves regions (including custom `define block` states and BlockEntity NBT!) into compressed `scriptcraft/schematics/<name>.nbt` files and pastes them anywhere with `0`/`90`/`180`/`270` rotation, `mirror x|z`, and `ignore_air`."
    },
    example: {
      ru: `# 1. Массовая замена всей лавы вокруг на обсидиан + полый купол
fill from -20 60 -20 to 20 80 20 with obsidian replacing lava
fill from 0 64 0 to 12 72 12 with glass hollow

# 2. Сохранение и мгновенная вставка арены с поворотом на 90°
save schematic "duel_arena_1" from 100 64 100 to 140 85 140 origin 120 64 120
paste schematic "duel_arena_1" at player rotate 90 ignore_air`,
      en: `# 1. Bulk-replace all lava with obsidian + build a hollow glass box
fill from -20 60 -20 to 20 80 20 with obsidian replacing lava
fill from 0 64 0 to 12 72 12 with glass hollow

# 2. Save and paste a duel arena rotated by 90 degrees
save schematic "duel_arena_1" from 100 64 100 to 140 85 140 origin 120 64 120
paste schematic "duel_arena_1" at player rotate 90 ignore_air`
    },
    since: "1.2.6", related: ["studio-schematics-editor", "eff-dynamic-worlds", "cond-v126-checks", "eff-set-block"]
  },
  {
    id: "eff-dynamic-worlds", category: "effects",
    name: {
      ru: "Динамические измерения на лету без перезапуска (create / unload / delete world)",
      en: "Live Dynamic Dimensions Without Restart (create / unload / delete world)"
    },
    syntax: [
      "create world \"<world_name>\" [type void|flat|normal|nether|end] [seed <number>]",
      "unload world \"<world_name>\"",
      "delete world \"<world_name>\""
    ],
    desc: {
      ru: "Создаёт, монтирует, выгружает и удаляет полноценные миры (`ServerLevel`) прямо во время работы сервера без рестарта — идеально для инстанс-данжей на группу, личных островов и временных арен мини-игр:\n• Типы генераторов: `void` (чистая пустота со стартовой платформой на `0, 64, 0` и мгновенной загрузкой), `flat` (суперплоский), `normal` (обычный мир), `nether`, `end`.\n• Созданные измерения автоматически сохраняются в `scriptcraft/worlds.json`, синхронизируются клиентам и готовы к `teleport player to location(0, 65, 0, \"scriptcraft:arena_1\")` в ту же миллисекунду! `delete world` безопасно эвакуирует игроков в обычный мир и стирает папку измерения с диска.",
      en: "Creates, mounts, unloads, and deletes full Minecraft dimensions (`ServerLevel`) at runtime with zero server restart — built for party dungeons, personal skyblock islands, and temporary minigame instances:\n• Generator types: `void` (instant empty void with a starter stone block at `0, 64, 0`), `flat`, `normal`, `nether`, `end`.\n• Worlds persist in `scriptcraft/worlds.json`, sync live to connected clients, and accept `teleport player to location(0, 65, 0, \"scriptcraft:arena_1\")` immediately! `delete world` safely evacuates players to Overworld spawn and removes the dimension folder from disk."
    },
    example: {
      ru: `command /duel_instance:
	set {_w} to "duel_%player%"
	create world {_w} type void
	paste schematic "duel_arena_1" at 0 64 0 in world {_w} ignore_air
	teleport player to location(0.5, 66, 0.5, {_w})
	send "&aИнстанс-арена &e%{_w}%&a создана!" to player`,
      en: `command /duel_instance:
	set {_w} to "duel_%player%"
	create world {_w} type void
	paste schematic "duel_arena_1" at 0 64 0 in world {_w} ignore_air
	teleport player to location(0.5, 66, 0.5, {_w})
	send "&aInstance dimension &e%{_w}%&a ready!" to player`
    },
    since: "1.2.6", related: ["eff-fill-schematics", "cond-v126-checks", "eff-teleport"]
  },
  {
    id: "struct-define-recipe", category: "structures",
    name: {
      ru: "Кастомные рецепты крафта, печей и камнереза с горячим /sc reload (define recipe)",
      en: "Custom Crafting, Smelting & Stonecutting Recipes with Hot /sc reload (define recipe)"
    },
    syntax: [
      "define recipe <id>:\n\ttype: shaped | shapeless | smelting | blasting | smoking | campfire | stonecutting\n\tresult: \"[<count>] <item_id>\"\n\tshape: \"ABA\", \" B \", \" B \"\n\tkeys: A = \"minecraft:diamond\", B = \"#minecraft:planks\"\n\tingredients: \"<item_or_#tag>\", ...\n\txp: <number>\n\ttime: <ticks>"
    ],
    desc: {
      ru: "Объявляет нативные рецепты Minecraft прямо в `.sc` скрипте (как для ванильных предметов и `#тегов`, так и для кастомных `define item` / `define block`) с **мгновенной горячей перезагрузкой по `/sc reload`**! Сервер пересобирает `RecipeManager` на лету и отправляет `ClientboundUpdateRecipesPacket` всем онлайн-игрокам — книга рецептов и JEI/REI обновляются без перезапуска мира. В **v1.4.3** редактировать сетку 3×3, печь и камнерез можно визуально прямо в **❖ Редакторе Studio** (ЛКМ по слоту — выбор предмета с автодополнением, ПКМ — очистка).",
      en: "Declares native Minecraft recipes directly inside `.sc` scripts (supporting vanilla items, `#tags`, and custom `define item` / `define block` IDs) with **instant hot-reload on `/sc reload`**! ScriptCraft updates `RecipeManager` in memory and broadcasts `ClientboundUpdateRecipesPacket` to all online players so the Recipe Book and JEI/REI refresh live without restarting. Since **v1.4.3**, you can build 3x3 crafting grids, furnaces, and stonecutter recipes visually inside **Studio ❖ Editor** (LMB a slot to pick an item with autocomplete, RMB to clear)."
    },
    example: {
      ru: `namespace gecko

# 1. Форменный крафт на верстаке 3x3
define recipe pulse_carbine_craft:
	type: shaped
	result: "gecko:pulse_carbine"
	shape: "IGI", "RDR", " S "
	keys: I = "minecraft:iron_ingot", G = "minecraft:amethyst_shard", R = "minecraft:redstone", D = "minecraft:diamond", S = "minecraft:netherite_scrap"

# 2. Выплавка в плавильной печи (100 тиков = 5 сек)
define recipe scrap_from_chainmail:
	type: blasting
	input: "minecraft:chainmail_chestplate"
	result: "2 minecraft:iron_ingot"
	xp: 0.8
	time: 100`,
      en: `namespace gecko

# 1. Shaped 3x3 crafting table recipe
define recipe pulse_carbine_craft:
	type: shaped
	result: "gecko:pulse_carbine"
	shape: "IGI", "RDR", " S "
	keys: I = "minecraft:iron_ingot", G = "minecraft:amethyst_shard", R = "minecraft:redstone", D = "minecraft:diamond", S = "minecraft:netherite_scrap"

# 2. Blast furnace recipe (100 ticks = 5 seconds)
define recipe scrap_from_chainmail:
	type: blasting
	input: "minecraft:chainmail_chestplate"
	result: "2 minecraft:iron_ingot"
	xp: 0.8
	time: 100`
    },
    since: "1.2.6", related: ["struct-define-item", "struct-define-block", "event-craft"]
  },
  {
    id: "eff-block-data-inventory", category: "effects",
    name: {
      ru: "Постоянные данные и встроенные инвентари любых блоков (block data / open block inventory)",
      en: "Persistent Block Data & Built-in Block Inventories (block data / open block inventory)"
    },
    syntax: [
      "set block data \"<key>\" at <targeted block | X Y Z | location> to <expr>",
      "block data \"<key>\" at <targeted block | X Y Z | location>",
      "delete block data [\"<key>\"] at <targeted block | X Y Z | location>",
      "open block inventory at <targeted block | X Y Z | location> [to <players>] [rows <1..6>] [named \"<title>\"]",
      "set slot <0..53> of <targeted block | block at X Y Z> to [<count>] <item>",
      "slot <0..53> of <targeted block | block at X Y Z>   |   clear block inventory at <pos>",
      "define block <id>:\n\tinventory: <1..6>\n\tinventory_title: \"<title>\""
    ],
    desc: {
      ru: "Превращает **абсолютно любой блок в мире** (как кастомный `define block` с опцией `inventory: 3`, так и любой ванильный блок по координатам!) в умное хранилище с постоянными данными и контейнером на `1..6` рядов:\n• **Сохранение на диск**: все ключи `block data` (владелец, PIN-код, заряд энергии, уровень генератора) и предметы в слотах автоматически сохраняются в `scriptcraft/variables/block_storage.json`.\n• **Авто-дроп при разрушении**: если блок сломан игроком или взорван крипером/ТНТ, все предметы из его инвентаря автоматически выпадают на землю, а `block data` очищается без утечек памяти!",
      en: "Turns **any block in the world** (both custom `define block` definitions with `inventory: 3` and any vanilla block coordinates!) into a persistent smart machine with key-value data and a `1..6` row container:\n• **Disk Persistence**: all `block data` keys (owner, PIN code, stored energy, machine tier) and container items automatically save to `scriptcraft/variables/block_storage.json`.\n• **Automatic Drop & Cleanup**: when a block is mined or destroyed by an explosion, its stored items drop naturally into the world and its `block data` is wiped automatically!"
    },
    example: {
      ru: `# 1. Кастомный блок-сейф со встроенным инвентарём на 3 ряда
define block cyber_safe:
	name: "&bКодовый сейф"
	hardness: 4.0
	inventory: 3
	inventory_title: "&b&lСейф корпорации"

# 2. Привязка владельца к любому поставленному сейфу и проверка доступа
on place:
	if "%block%" is "scriptcraft:cyber_safe":
		set block data "owner" at location(%x%, %y%, %z%, "%world%") to "%uuid%"

on right click:
	if "%block%" is "scriptcraft:cyber_safe":
		if block data "owner" at targeted block is not "%uuid%":
			cancel event
			send actionbar "&c🔒 Доступ запрещён! Это чужой сейф." to player`,
      en: `# 1. Custom safe block with a built-in 3-row container
define block cyber_safe:
	name: "&bKeypad Safe"
	hardness: 4.0
	inventory: 3
	inventory_title: "&b&lCorporate Vault"

# 2. Bind owner UUID on placement and guard access on right-click
on place:
	if "%block%" is "scriptcraft:cyber_safe":
		set block data "owner" at location(%x%, %y%, %z%, "%world%") to "%uuid%"

on right click:
	if "%block%" is "scriptcraft:cyber_safe":
		if block data "owner" at targeted block is not "%uuid%":
			cancel event
			send actionbar "&c🔒 Access denied! Vault belongs to another player." to player`
    },
    since: "1.2.6", related: ["struct-define-block", "cond-v126-checks", "event-right-click"]
  },
  {
    id: "cond-v126-checks", category: "conditions",
    name: {
      ru: "Проверки v1.2.6: raycast hit, is riding, world/schematic exists и block has data",
      en: "v1.2.6 Conditions: raycast hit, is riding, world/schematic exists & block has data"
    },
    syntax: [
      "if raycast hit [entity | block]:   |   if raycast missed:",
      "if <player/entity> is [not] riding:",
      "if world \"<world_name>\" exists:   |   if world \"<world_name>\" does not exist:",
      "if schematic \"<schematic_name>\" exists:",
      "if world screen \"<screen_id>\" exists:",
      "if targeted block has data [\"<key>\"]:   |   if block at <loc> has no data \"<key>\":"
    ],
    desc: {
      ru: "Набор условий для новых систем версии `1.2.6`: проверка попадания последнего 3D-луча (`raycast hit`, `raycast hit entity`, `raycast hit block`), нахождения игрока в транспорте или на сиденье (`player is riding`), существования динамического измерения, файла `.nbt` схематики или мирового 3D-экрана, а также наличия привязанных данных у блока (`has data`).",
      en: "Conditions for `1.2.6` engine systems: check whether the last 3D raycast struck a target (`raycast hit`, `raycast hit entity`, `raycast hit block`), whether an entity/player is mounted (`player is riding`), whether a dynamic world, `.nbt` schematic, or 3D world screen exists, and whether a block holds custom data (`has data`)."
    },
    example: {
      ru: `if player is riding:
	send "&aВы за рулём: %vehicle of player%" to player
if schematic "boss_room" exists:
	if world "dungeon_1" does not exist:
		create world "dungeon_1" type void`,
      en: `if player is riding:
	send "&aCurrently driving: %vehicle of player%" to player
if schematic "boss_room" exists:
	if world "dungeon_1" does not exist:
		create world "dungeon_1" type void`
    },
    since: "1.2.6", related: ["eff-raycast", "eff-vehicles-mount", "eff-dynamic-worlds", "eff-block-data-inventory"]
  },
  {
    id: "expr-real-time", category: "expressions",
    name: {
      ru: "Реальное время и дата (сервер и клиент)",
      en: "Real-World Date & Time (Server & Client)"
    },
    syntax: [
      "formatted date [\"<pattern>\"]   |   formatted time [\"<pattern>\"]   |   formatted datetime [\"<pattern>\"]",
      "real date | real time | real datetime | now formatted as \"<pattern>\"",
      "real year | real month | real day | real hour | real minute | real second",
      "%client_time% | %client_time_sec% | %client_date% | %client_datetime%"
    ],
    desc: {
      ru: "Отформатированная реальная дата и время по часовому поясу **сервера** (выражения `formatted date`, `formatted time`, `formatted datetime`, `now formatted as \"dd.MM.yyyy HH:mm\"`, а также числа `real year/month/day/hour/minute/second`) и по локальному времени **клиента игрока** без сетевых пакетов в HUD, GUI и 3D-экранах (`%client_time%` → `21:50`, `%client_time_sec%` → `21:50:15`, `%client_date%` → `06.12.2026`, `%client_datetime%`).",
      en: "Formatted real-world date & time in the **server's** timezone (`formatted date`, `formatted time`, `formatted datetime`, `now formatted as \"dd.MM.yyyy HH:mm\"`, plus numeric `real year/month/day/hour/minute/second`) and zero-packet **client local time** placeholders in HUD, GUI & 3D World Screens (`%client_time%` → `21:50`, `%client_time_sec%` → `21:50:15`, `%client_date%` → `06.12.2026`, `%client_datetime%`)."
    },
    example: {
      ru: `# Серверное реальное время в чате и логах
command /clock:
	cooldown: 10 seconds
	cooldown message: "&cПодождите ещё %remaining time%!"
	send "&bСервер: &f%formatted datetime%" to sender
	send "&7Свой формат: &e%now formatted as \"dd.MM HH:mm\"%" to sender

# Локальное время клиента прямо в HUD (обновляется каждый кадр!)
on join:
	create hud "real_clock" for player:
		text "&b🕒 %client_time_sec%  &7(%client_date%)" at 8 8 anchor top_right shadow`,
      en: `# Server real-world time in chat & logs
command /clock:
	cooldown: 10 seconds
	cooldown message: "&cWait %remaining time%!"
	send "&bServer: &f%formatted datetime%" to sender
	send "&7Custom format: &e%now formatted as \"dd.MM HH:mm\"%" to sender

# Client local real-world clock in HUD (zero packets, live every frame!)
on join:
	create hud "real_clock" for player:
		text "&b🕒 %client_time_sec%  &7(%client_date%)" at 8 8 anchor top_right shadow`
    },
    since: "1.2.9", related: ["struct-command", "hud-create"]
  },
  {
    id: "cond-shorthands", category: "conditions",
    name: { ru: "Сокращения условий, группировка и sender", en: "Condition shorthands, grouping & sender" },
    syntax: [
      "if {a} and {b} is not set:   |   if {a}, {b} and {c} are not set:",
      "if {a} or {b} is set:   |   if {a} and {b} > 0:   |   if {a} and {b} is \"ok\":",
      "doesn't have / does not have   |   doesn't contain / does not contain",
      "isn't / is not   |   aren't / are not   |   hasn't / has not   |   didn't / did not   |   can't / cannot",
      "if player contains <item>:   |   if player doesn't contain <item>:",
      "sender / %sender% / sender's <prop>   (players & console in commands)"
    ],
    desc: {
      ru: "Удобные сокращения и естественный синтаксис **v1.3.3**:\n• **Группировка левой части:** вместо `if {var} is not set and {var2} is not set:` пишите коротко `if {var} and {var2} is not set:` или `if {a}, {b} and {c} are not set:` (работает с `is [not] set`, `is [not] empty`, `is [not] in {list::*}`, `contains`, `>`, `<`, `>=`, `<=`, `is`).\n• **Английские сокращения (работают ОБА варианта — полный и короткий):** `doesn't have` / `does not have`, `doesn't contain` / `does not contain`, `don't have`, `don't contain`, `isn't` / `is not`, `aren't` / `are not`, `hasn't` / `has not`, `didn't` / `did not`, `can't` / `cannot`.\n• **Инвентарь через `contains`:** `if player doesn't contain diamond:` и `if player does not contain diamond:` работают как синоним `has` / `doesn't have`.\n• **Исправленный `sender`:** работает везде в командах как полный аналог `player` — в `send`, `if sender has permission`, `if sender is op`, `sender's world`, `%sender%`, включая выполнение из консоли сервера без ошибок.",
      en: "Natural shorthands and grouped conditions introduced in **v1.3.3**:\n• **Grouped left-hand checks:** instead of `if {var} is not set and {var2} is not set:`, write `if {var} and {var2} is not set:` or `if {a}, {b} and {c} are not set:` (works with `is [not] set`, `is [not] empty`, `is [not] in {list::*}`, `contains`, `>`, `<`, `>=`, `<=`, `is`).\n• **English contractions (BOTH full and contracted forms work):** `doesn't have` / `does not have`, `doesn't contain` / `does not contain`, `don't have`, `don't contain`, `isn't` / `is not`, `aren't` / `are not`, `hasn't` / `has not`, `didn't` / `did not`, `can't` / `cannot`.\n• **Inventory `contains` alias:** `if player doesn't contain diamond:` and `if player does not contain diamond:` act as inventory checks alongside `has` / `doesn't have`.\n• **Fixed `sender`:** works everywhere in commands as a drop-in alias for `player` — in `send`, `if sender has permission`, `if sender is op`, `sender's world`, `%sender%`, including console execution without errors."
    },
    example: {
      ru: `# Группировка нескольких переменных + сокращения + sender из консоли и от игрока
command /reward [text] [number]:
	executable by: players and console
	if sender isn't op and sender doesn't have permission "server.reward":
		send "&cНет прав, %sender%!" to sender
		stop
	if arg-1 and arg-2 is not set:
		send "&eИспользование: /reward <игрок> <монеты>" to sender
		stop
	if {bonus::%arg-1%} and {vip::%arg-1%} are not set:
		send "&7Выдаётся базовая награда для %arg-1%" to sender
	add arg-2 to {coins::%arg-1%}
	send "&a%sender% выдал %arg-2% монет игроку %arg-1%!" to sender

# Проверка инвентаря через doesn't contain / does not have (оба варианта работают!)
command /craftkey:
	if player doesn't contain diamond:
		send "&cНужен хотя бы 1 алмаз в инвентаре!" to player
		stop
	if player doesn't have gold_ingot:
		send "&cНужен золотой слиток!" to player
		stop
	send "&aКлюч успешно создан!" to player`,
      en: `# Grouped variable checks + contractions + console-safe sender
command /reward [text] [number]:
	executable by: players and console
	if sender isn't op and sender doesn't have permission "server.reward":
		send "&cNo permission, %sender%!" to sender
		stop
	if arg-1 and arg-2 is not set:
		send "&eUsage: /reward <player> <coins>" to sender
		stop
	if {bonus::%arg-1%} and {vip::%arg-1%} are not set:
		send "&7Granting base reward to %arg-1%" to sender
	add arg-2 to {coins::%arg-1%}
	send "&a%sender% gave %arg-2% coins to %arg-1%!" to sender

# Inventory check using doesn't contain / doesn't have (both full and short work!)
command /craftkey:
	if player doesn't contain diamond:
		send "&cYou need at least 1 diamond in your inventory!" to player
		stop
	if player doesn't have gold_ingot:
		send "&cYou also need a gold ingot!" to player
		stop
	send "&aKey crafted!" to player`
    },
    since: "1.3.3", related: ["cond-var-set","cond-and","list-conditions","struct-command"]
  },
  {
    id: "vanilla-ui-replace", category: "screen",
    name: { ru: "Замена ванильных меню, HUD и open vanilla (v1.4.0)", en: "Vanilla Menu & HUD Replacement + open vanilla (v1.4.0)" },
    syntax: [
      "on open <pause|chat|inventory|death|stats|social|sleep|advancements|options|controls|video|sound|language|resource_packs|chest|crafting|furnace|anvil|villager|tab>:",
      "on close tab:   |   on tab close:",
      "open vanilla <pause|options|controls|video|sound|language|resource_packs|skin_customization|chat_settings|accessibility|stats|social|advancements|chat|inventory|lan|respawn|disconnect> [for <target>]",
      "button \"Respawn\" ... run \"vanilla:respawn\"   |   run \"vanilla:options\"   |   run \"vanilla:disconnect\"",
      "hide vanilla <hotbar|vitals|bossbar|scoreboard|crosshair|debug|tab|chat|resource_overlay|portal|vignette|sleep_fade|spyglass|helmet|frostbite|all> [for <target>]"
    ],
    desc: {
      ru: "Глобальная система полной замены ванильных меню **и HUD-оверлеев** Minecraft на собственные экраны и интерфейсы (**v1.3.3**, значительно расширено в **v1.4.0**):\n• **Системные меню и экраны (`on open <menu>:` + `cancel event`):** `pause` (ESC), `chat` (T / `/`), `inventory` (E — включая `creative_inventory`), `death` (экран смерти с кнопкой `run \"vanilla:respawn\"` и эффектом `open vanilla respawn for player`), `advancements` (L), `stats`, `social` (P), `sleep` (кровать), `options`, `controls`, `video`, `sound`, `language`, `resource_packs`, `skin_customization`, `chat_settings`, `command_block`, `book`, `sign`.\n• **Контейнеры:** `chest` (включая `ender_chest`), `crafting`, `furnace` (включая `blast_furnace`, `smoker`), `anvil`, `enchanting`, `brewing`, `villager`, `barrel`, `shulker`, `hopper`, `dispenser`, `dropper`, `lectern`, `smithing`, `grindstone`, `loom`, `cartography`, `stonecutter`, `horse`, `beacon`.\n• **Ванильные HUD-оверлеи (`hide vanilla <part>` + `create hud`):** `tab` (`on open tab:` / `on close tab:`), `hotbar`, `vitals` (HP+Еда+Броня+Воздух+Опыт одной командой), `bossbar`, `scoreboard`, `crosshair`, `debug` (F3), `chat`, `resource_overlay` (встроенная карточка загрузки ресурсов), `portal`, `vignette`, `sleep_fade`, `spyglass`, `helmet`, `frostbite`.\n• **Studio GUI/HUD Editor (v1.4.0):** в верхнем тулбаре доступна кнопка-выбор **Замена ванильного UI** с 2-колоночным окном: **14 ванильных меню (GUI)** слева и **8 ванильных HUD (включая Экран загрузки и F3)** справа — клик привязывает текущий экран/HUD, а кнопка **`[+]`** мгновенно генерирует готовый шаблон с правильной обёрткой (`on open ...: cancel event`, `hide vanilla ...`, `on resource download/reload`).",
      en: "Global system for replacing Minecraft's built-in **GUI menus AND HUD overlays** with your own custom screens and HUDs (**v1.3.3**, massively expanded in **v1.4.0**):\n• **System Menus & Screens (`on open <menu>:` + `cancel event`):** `pause` (ESC), `chat` (T / `/`), `inventory` (E — also matches `creative_inventory`), `death` (custom death screen with `run \"vanilla:respawn\"` & `open vanilla respawn for player`), `advancements` (L), `stats`, `social` (P), `sleep` (bed screen), `options`, `controls`, `video`, `sound`, `language`, `resource_packs`, `skin_customization`, `chat_settings`, `command_block`, `book`, `sign`.\n• **Containers:** `chest` (also `ender_chest`), `crafting`, `furnace` (also `blast_furnace`, `smoker`), `anvil`, `enchanting`, `brewing`, `villager`, `barrel`, `shulker`, `hopper`, `dispenser`, `dropper`, `lectern`, `smithing`, `grindstone`, `loom`, `cartography`, `stonecutter`, `horse`, `beacon`.\n• **Vanilla HUD Overlays (`hide vanilla <part>` + `create hud`):** `tab` (`on open tab:` / `on close tab:`), `hotbar`, `vitals` (HP+Food+Armor+Air+XP shorthand), `bossbar`, `scoreboard`, `crosshair`, `debug` (F3), `chat`, `resource_overlay` (built-in resource download card), `portal`, `vignette`, `sleep_fade`, `spyglass`, `helmet`, `frostbite`.\n• **Studio GUI/HUD Editor (v1.4.0):** the toolbar includes a 2-column **Vanilla UI & HUD Replacement Picker** with **14 Vanilla GUI Menus** on the left and **8 Vanilla HUD Overlays (including Loading Screen & F3 Debug)** on the right — click any row to bind the current screen/HUD, or click **`[+]`** to generate a complete preset with proper `on open`, `hide vanilla`, or `on resource download/reload` wrappers."
    },
    example: {
      ru: `# 1. Кастомный чат на клавишу T с отправкой сообщений и команд
function SendCustomChat(p: player):
	set {-msg} to value of screen element "chat_in" of p
	if {-msg} is set and {-msg} is not empty:
		make p say {-msg}
	close screen for p

on open chat:
	cancel event
	open screen "Кастомный чат" to player dim false:
		box at 12 -14 size 280x34 anchor bottom_left color #E60B1220 border #38BDF8 radius 6
		input "" id "chat_in" at 18 -21 size 204x20 anchor bottom_left placeholder "Напишите сообщение..."
		button "Отпр." at 228 -21 size 56x20 anchor bottom_left run function SendCustomChat(player)

# 2. Открыть ванильные настройки видео командой
command /video:
	open vanilla video for player`,
      en: `# 1. Custom chat screen on T key with message & /command dispatch
function SendCustomChat(p: player):
	set {-msg} to value of screen element "chat_in" of p
	if {-msg} is set and {-msg} is not empty:
		make p say {-msg}
	close screen for p

on open chat:
	cancel event
	open screen "Custom Chat" to player dim false:
		box at 12 -14 size 280x34 anchor bottom_left color #E60B1220 border #38BDF8 radius 6
		input "" id "chat_in" at 18 -21 size 204x20 anchor bottom_left placeholder "Type a message..."
		button "Send" at 228 -21 size 56x20 anchor bottom_left run function SendCustomChat(player)

# 2. Open vanilla video settings directly via command
command /video:
	open vanilla video for player`
    },
    since: "1.3.3", related: ["event-open","eff-open-screen","hud-vanilla"]
  },
  {
    id: "gui-rich-colors", category: "screen",
    name: { ru: "Цвета HEX, RGB и & в кастомных шрифтах (.ttf/.otf)", en: "HEX, RGB & & colors in custom fonts (.ttf/.otf)" },
    syntax: [
      "&#RRGGBB<text>   |   <#RRGGBB><text>   |   &x&R&R&G&G&B&B<text>",
      "<rgb(255,120,40)><text>   |   &rgb(255,120,40)<text>",
      "&0..&f  &l (bold)  &o (italic)  &n (underline)  &m (strikethrough)  &r (reset)"
    ],
    desc: {
      ru: "Полноценная поддержка встроенных цветовых тегов и стилей в **кастомных `.ttf`/`.otf` шрифтах**, ванильных шрифтах, HUD, 3D-экранах и чате (**v1.3.3**):\n• **HEX-цвета:** `&#38BDF8`, `<#FF55AA>` или `&x&3&8&B&D&F&8`.\n• **RGB-цвета:** `<rgb(56,189,248)>` или `&rgb(255, 200, 0)`.\n• **Коды `&` и стили:** `&0..&f`, `&l` (жирный), `&o` (курсив), `&n` (подчёркивание), `&m` (зачёркивание), `&r` (сброс к базовому цвету элемента).\n• Сам тег при рендере **невидим** и меняет цвет всего текста после него — можно красить отдельные слова разными HEX/RGB оттенками в одной строке!\n• **В палитре Studio GUI/HUD Editor** появились кнопки **HEX** (копирует `&#RRGGBB`), **RGB** (копирует `<rgb(R,G,B)>`) и **+Текст** (вставляет тег прямо в текст выбранного элемента).",
      en: "Full inline color & style tag support inside **custom `.ttf`/`.otf` fonts**, vanilla fonts, HUDs, 3D World Screens, and chat (**v1.3.3**):\n• **HEX colors:** `&#38BDF8`, `<#FF55AA>`, or `&x&3&8&B&D&F&8`.\n• **RGB colors:** `<rgb(56,189,248)>` or `&rgb(255, 200, 0)`.\n• **Classic `&` codes & styles:** `&0..&f`, `&l` (bold), `&o` (italic), `&n` (underline), `&m` (strikethrough), `&r` (reset to base color).\n• Tags are **invisible** when rendered and color all following text — mix multiple HEX & RGB shades inside a single custom-font line!\n• **Studio GUI/HUD Color Picker** now includes **HEX** (copies `&#RRGGBB`), **RGB** (copies `<rgb(R,G,B)>`), and **+Text** (inserts the tag straight into the selected node's text)."
    },
    example: {
      ru: `# Несколько HEX, RGB и &-цветов в одном элементе с кастомным TTF-шрифтом
command /banner:
	open screen "Профиль" to player:
		box at 0 0 size 240x90 anchor center color #E60E1525 border #38BDF8 radius 8
		text "&#38BDF8&lИГРОК: <rgb(255,215,90)>%player% &r· <#4ADE80>ОНЛАЙН" at 0 -16 anchor center font "fonts/montserrat.ttf" font_size 14 shadow
		text "<rgb(148,163,184)>Баланс: &#FACC15%{coins::%player%}% ⛁ &r| &c❤ %health%" at 0 12 anchor center font "fonts/montserrat.ttf" font_size 11 shadow

# Те же HEX и RGB теги работают и в чате
command /colortest:
	send "&#FF6B6BПривет, <rgb(56,189,248)>%player%&r! <#4ADE80>HEX и RGB работают везде!" to player`,
      en: `# Multiple HEX, RGB & &-colors inside one custom TTF font element
command /banner:
	open screen "Profile" to player:
		box at 0 0 size 240x90 anchor center color #E60E1525 border #38BDF8 radius 8
		text "&#38BDF8&lPLAYER: <rgb(255,215,90)>%player% &r· <#4ADE80>ONLINE" at 0 -16 anchor center font "fonts/montserrat.ttf" font_size 14 shadow
		text "<rgb(148,163,184)>Coins: &#FACC15%{coins::%player%}% &r| &c❤ %health%" at 0 12 anchor center font "fonts/montserrat.ttf" font_size 11 shadow

# The exact same HEX and RGB tags also work in chat
command /colortest:
	send "&#FF6B6BHello, <rgb(56,189,248)>%player%&r! <#4ADE80>HEX & RGB work everywhere!" to player`
    },
    since: "1.3.3", related: ["eff-open-screen","hud-create","eff-send"]
  },
  {
    id: "cond-player-animation", category: "conditions",
    name: { ru: "Условия анимаций игрока (PlayerAnimatorAPI)", en: "Player Animation Conditions (PlayerAnimatorAPI)" },
    syntax: [
      "if [player] animation \"<id>\" exists:   |   does not exist / doesn't exist",
      "if <player> is [not] playing [player] animation [\"<id>\"]:",
      "if <player> has [not|no] [player] animation \"<id>\":   |   doesn't have [player] animation \"<id>\"",
      "if [player] animation [\"<id>\"] of <player> is playing | has started | has finished | has ended:",
      "current [player] animation of <player>   |   <player>'s animation"
    ],
    desc: {
      ru: "Отдельный набор условий и выражений строго для **PlayerAnimatorAPI** (анимации игроков из `assets/<ns>/player_animation[s]/`, без смешивания с GeckoLib) (**v1.3.5**):\n• **Существование файла:** `player animation \"gecko:wave\" exists` / `doesn't exist` (поиск по регистронезависимому пути в `resources/`).\n• **Активное проигрывание:** `player is playing [player] animation [\"gecko:wave\"]` (без имени проверяет любую запущенную анимацию игрока).\n• **Старт и завершение:** `player animation \"gecko:wave\" of player has started`, `player animation \"gecko:wave\" of player has finished` / `has ended` (точно учитывает `speed`, режим `ONCE` / `HOLD_LAST` / `LOOP` и цепочки автоперехода `nextAnimation`).\n• **Текущая анимация:** `current player animation of player` или `player's animation` возвращает ID активной анимации игрока либо `\"none\"`.\n• Для 3D-сущностей, блоков и предметов GeckoLib используется отдельный синтаксис `geo` (`cond-geo-animation`).",
      en: "Dedicated condition and expression suite strictly for **PlayerAnimatorAPI** (player animations from `assets/<ns>/player_animation[s]/`, kept completely separate from GeckoLib) (**v1.3.5**):\n• **File existence:** `player animation \"gecko:wave\" exists` / `doesn't exist` (case-insensitive lookup inside `resources/`).\n• **Active playback:** `player is playing [player] animation [\"gecko:wave\"]` (omitting the name checks whether any player animation is active).\n• **Started & finished state:** `player animation \"gecko:wave\" of player has started`, `player animation \"gecko:wave\" of player has finished` / `has ended` (accurately tracks `speed`, `ONCE` / `HOLD_LAST` / `LOOP`, and chained `nextAnimation` transitions).\n• **Current animation expression:** `current player animation of player` or `player's animation` returns the active animation ID or `\"none\"`.\n• For GeckoLib 3D entities, blocks, and items, use the separate `geo` syntax (`cond-geo-animation`)."
    },
    example: {
      ru: `# Проверка существования, проигрывания и завершения анимации игрока (PlayerAnimatorAPI)
command /emote <text>:
	trigger:
		if player animation arg-1 doesn't exist:
			send "&cАнимация игрока '%arg-1%' не найдена в resources!" to player
			stop
		if player is playing player animation:
			send "&eСейчас уже играет: %current player animation of player%" to player
			stop
		play player animation arg-1 on player
		wait 2 seconds
		if player animation arg-1 of player has finished:
			send "&aАнимация %arg-1% завершена!" to player`,
      en: `# Check existence, active playback & completion for PlayerAnimatorAPI
command /emote <text>:
	trigger:
		if player animation arg-1 doesn't exist:
			send "&cPlayer animation '%arg-1%' was not found in resources!" to player
			stop
		if player is playing player animation:
			send "&eAlready playing: %current player animation of player%" to player
			stop
		play player animation arg-1 on player
		wait 2 seconds
		if player animation arg-1 of player has finished:
			send "&aAnimation %arg-1% finished!" to player`
    },
    since: "1.3.5", related: ["event-player-anim","eff-player-animation","cond-geo-animation","studio-anim-editor"]
  },
  {
    id: "cond-geo-animation", category: "conditions",
    name: { ru: "Условия анимаций GeckoLib (мобы, блоки, предметы, пропы)", en: "GeckoLib Animation Conditions (Entities, Blocks, Items, Props)" },
    syntax: [
      "if <entity> is [not] playing geo animation [\"<name>\"]:   |   <entity> has [not] geo animation \"<name>\"",
      "if geo [entity|mob] animation [\"<name>\"] of <entity> is playing | has started | has finished | exists:",
      "if <targeted block | event-block | loop-block | block at loc> is [not] playing geo animation [\"<name>\"]:",
      "if <targeted block | event-block | loop-block | block at loc> has [not] geo animation \"<name>\":",
      "if geo block animation [\"<name>\"] of <block> is playing | has started | has finished | exists:",
      "if <player>'s tool|offhand is [not] playing geo animation [\"<name>\"]:   |   has [not] geo animation \"<name>\"",
      "if geo item animation [\"<name>\"] of <player> [in offhand] is playing | has started | has finished | exists:",
      "if [geo] prop \"<slot>\" animation [\"<name>\"] of <entity> is playing | has started | has finished | exists:",
      "if [geo] prop \"<slot>\" of <entity> is [not] playing [geo] animation [\"<name>\"]:",
      "current geo [entity|mob] animation of <entity>   |   current geo block animation of <block>   |   current geo item animation of <player> [offhand]   |   current [geo] prop \"<slot>\" animation of <entity>"
    ],
    desc: {
      ru: "Отдельный синтаксис условий и выражений строго для **GeckoLib** (3D-сущности/мобы, 3D-блоки, 3D-предметы и 3D-пропы `attach prop`, без пересечения с PlayerAnimatorAPI) (**v1.3.5**, расширено для пропов в **v1.5.7**):\n• **Сущности и мобы:** `targeted entity is playing geo animation \"attack\"`, `targeted entity has geo animation \"roar\"`, `geo mob animation \"roar\" of last spawned entity has finished`, `current geo entity animation of targeted entity`.\n• **3D-блоки:** `targeted block is playing geo animation \"open\"`, `loop-block has geo animation \"open\"`, `geo block animation \"open\" of event-block has finished`, `current geo block animation of targeted block`.\n• **3D-предметы:** `player's tool is playing geo animation \"reload\"`, `player's offhand has geo animation \"fire\"`, `geo item animation \"reload\" of player has finished`, `current geo item animation of player [offhand]`.\n• **3D-пропы (`attach prop`):** `geo prop \"cap\" animation \"spin\" of player is playing`, `prop \"cap\" of player is playing geo animation \"spin\"`, `geo prop \"cap\" animation of player has finished`, `current geo prop \"cap\" animation of player`.\n• Поддерживаются отрицания (`isn't playing`, `doesn't have`, `has not started`, `has not finished`, `does not exist`).",
      en: "Dedicated condition and expression syntax strictly for **GeckoLib** (3D entities/mobs, 3D blocks, 3D items, and attached 3D props `attach prop` — kept separate from PlayerAnimatorAPI) (**v1.3.5**, expanded with props in **v1.5.7**):\n• **Entities & mobs:** `targeted entity is playing geo animation \"attack\"`, `targeted entity has geo animation \"roar\"`, `geo mob animation \"roar\" of last spawned entity has finished`, `current geo entity animation of targeted entity`.\n• **3D blocks:** `targeted block is playing geo animation \"open\"`, `loop-block has geo animation \"open\"`, `geo block animation \"open\" of event-block has finished`, `current geo block animation of targeted block`.\n• **3D items:** `player's tool is playing geo animation \"reload\"`, `player's offhand has geo animation \"fire\"`, `geo item animation \"reload\" of player has finished`, `current geo item animation of player [offhand]`.\n• **3D props (`attach prop`):** `geo prop \"cap\" animation \"spin\" of player is playing`, `prop \"cap\" of player is playing geo animation \"spin\"`, `geo prop \"cap\" animation of player has finished`, `current geo prop \"cap\" animation of player`.\n• Full negation support (`isn't playing`, `doesn't have`, `has not started`, `has not finished`, `does not exist`)."
    },
    example: {
      ru: `# Проверки GeckoLib-анимаций для мобов, блоков, предметов и пропов
command /checkgeo:
	trigger:
		if targeted entity has geo animation "roar" and targeted entity isn't playing geo animation "roar":
			play geo mob animation "roar" on targeted entity once
		if targeted block has geo animation "open" and geo block animation "open" of targeted block has finished:
			send "&aДверь полностью открыта! (%current geo block animation of targeted block%)" to player
		if player's tool is playing geo animation "reload":
			send "&7Идёт перезарядка: %current geo item animation of player%" to player
		if geo prop "cap" animation "spin" of player is playing:
			send "&bКепка крутится: %current geo prop \"cap\" animation of player%" to player`,
      en: `# GeckoLib animation checks for mobs, blocks, held items & attached props
command /checkgeo:
	trigger:
		if targeted entity has geo animation "roar" and targeted entity isn't playing geo animation "roar":
			play geo mob animation "roar" on targeted entity once
		if targeted block has geo animation "open" and geo block animation "open" of targeted block has finished:
			send "&aDoor is fully open! (%current geo block animation of targeted block%)" to player
		if player's tool is playing geo animation "reload":
			send "&7Reloading: %current geo item animation of player%" to player
		if geo prop "cap" animation "spin" of player is playing:
			send "&bCap spinning: %current geo prop \"cap\" animation of player%" to player`
    },
    since: "1.3.5", related: ["event-geo-anim","eff-geo-entity","eff-geo-item-block","eff-prop-attach","cond-player-animation"]
  },
  {
    id: "expr-timespan", category: "expressions",
    name: {
      ru: "Интервалы времени (timespan), парсинг и таймеры",
      en: "Timespans (timespan), Parsing & Duration Math"
    },
    syntax: [
      "<expression> parsed as timespan | duration | time span",
      "<number> ticks|seconds|minutes|hours|days|weeks|months|years",
      "1 day 2 hours 30 minutes   |   a second | a minute | an hour | a day",
      "<timespan> from now   |   <timespan> ago   |   difference between <A> and <B>",
      "add <timespan> to {var}   |   remove <timespan> from {var}",
      "wait <timespan>   |   every 1 hour:   |   command /cmd <timespan>:"
    ],
    desc: {
      ru: "Полноценная поддержка типа `timespan` в стиле Skript (**v1.3.4**):\n• **Парсинг из текста (`parsed as timespan` / `duration` / `time span`):** понимает `\"10s\"`, `\"5m\"`, `\"2h\"`, `\"7d\"`, `\"40 ticks\"`, `\"1d 2h 30m 15s\"`, `\"1 minute and 30 seconds\"`, `\"5 мин\"` и др. Если строка неверная — вернёт `<none>` (`is not set`).\n• **Литералы длительности прямо в коде:** `set {timer::%player%} to 10 minutes`, `set {_t} to 1 day 2 hours`, `remove 1 second from {timer::%loop-index%}`, `if {timer::%loop-index%} is smaller than or equal to 0 seconds:`.\n• **Относительное время и разница:** `5 minutes from now`, `30 seconds ago`, `difference between {last} and now`.\n• **Красивый вывод и хранение:** сохраняется в `variables.json` между перезапусками, в чате выводится читаемо (`\"9 minutes 59 seconds\"`), а в числах и сравнениях автоматически работает в секундах (`{t} <= 0 seconds`, `{t} <= 0`, `wait {_t}`, `add group \"vip\" to player for {_t}`).",
      en: "Full Skript-compatible `timespan` type support (**v1.3.4**):\n• **Text parsing (`parsed as timespan` / `duration` / `time span`):** understands `\"10s\"`, `\"5m\"`, `\"2h\"`, `\"7d\"`, `\"40 ticks\"`, `\"1d 2h 30m 15s\"`, `\"1 minute and 30 seconds\"`, etc. Returns `<none>` (`is not set`) for invalid inputs.\n• **Inline duration literals:** `set {timer::%player%} to 10 minutes`, `set {_t} to 1 day 2 hours`, `remove 1 second from {timer::%loop-index%}`, `if {timer::%loop-index%} is smaller than or equal to 0 seconds:`.\n• **Relative timestamps & differences:** `5 minutes from now`, `30 seconds ago`, `difference between {last} and now`.\n• **Human-readable display & persistence:** persists cleanly in `variables.json`, formats nicely in chat (`\"9 minutes 59 seconds\"`), and evaluates numerically in seconds for math, comparisons (`{t} <= 0 seconds`), `wait {_t}`, and LuckPerms durations (`for {_t}`)."
    },
    example: {
      ru: `# Временная роль с обратным отсчётом в timespan
command /temprole <player> <text> <text>:
	executable by: players, console
	permission: roles.admin
	trigger:
		set {_dur} to arg-3 parsed as timespan
		if {_dur} is not set:
			send "&cНеверная длительность! Пример: 10m, 2h, 1d 30m" to sender
			stop
		set {role::timer::%arg-1%} to {_dur}
		set {role::name::%arg-1%} to arg-2
		send "&aРоль %arg-2% выдана %arg-1% на %{_dur}%" to sender

every 1 second:
	loop {role::timer::*}:
		remove 1 second from {role::timer::%loop-index%}
		if {role::timer::%loop-index%} is smaller than or equal to 0 seconds:
			delete {role::timer::%loop-index%}
			delete {role::name::%loop-index%}`,
      en: `# Temporary role with a countdown timespan
command /temprole <player> <text> <text>:
	executable by: players, console
	permission: roles.admin
	trigger:
		set {_dur} to arg-3 parsed as timespan
		if {_dur} is not set:
			send "&cInvalid duration! Example: 10m, 2h, 1d 30m" to sender
			stop
		set {role::timer::%arg-1%} to {_dur}
		set {role::name::%arg-1%} to arg-2
		send "&aGranted role %arg-2% to %arg-1% for %{_dur}%" to sender

every 1 second:
	loop {role::timer::*}:
		remove 1 second from {role::timer::%loop-index%}
		if {role::timer::%loop-index%} is smaller than or equal to 0 seconds:
			delete {role::timer::%loop-index%}
			delete {role::name::%loop-index%}`
    },
    since: "1.3.4", related: ["expr-parsed-as","struct-every","struct-wait","cond-natural-aliases"]
  },
  {
    id: "cond-natural-aliases", category: "conditions",
    name: {
      ru: "Глобальные алиасы сравнений, скобки, not и мульти-проверки",
      en: "Global Comparison Aliases, Parentheses, not & Multi-Checks"
    },
    syntax: [
      "<A> [is] [not] smaller|less|lower than [or equal [to]] <B>   (< , <=)",
      "<A> [is] [not] greater|larger|more|bigger|higher than [or equal [to]] <B>   (> , >=)",
      "<A> [is] [not] at least | at most | above | over | below | under <B>",
      "<A> => <B>   |   <A> =< <B>   |   <A> <> <B>   |   <A> [is] [not] equal to <B>   |   <A> equals <B>",
      "<A> is [not] between <min> and <max>   |   {var} exists   |   {var} does not exist",
      "if not <condition>:   |   if (<cond1> or <cond2>) and <cond3>:   |   if {flag}:",
      "if player has permission \"a\" or \"b\":   |   if player is in creative or spectator:"
    ],
    desc: {
      ru: "Глобальные Skript-алиасы и естественные сравнения во всех условиях (**v1.3.4**):\n• **Словесные сравнения и символы:** `smaller/less than or equal [to]` (`<=`, `=<`, `at most`), `greater/larger/more than or equal [to]` (`>=`, `=>`, `at least`), `smaller/less than` (`<`, `below`, `under`), `greater/larger/more than` (`>`, `above`, `over`), `is [not] equal to` / `equals` / `does not equal` / `<>` (`is` / `is not`). Поддерживаются и отрицания вроде `is not smaller than` (`>=`).\n• **Диапазон и существование:** `if {lvl} is between 1 and 10:`, `if {lvl} is not between 5 and 15:`, `if {var} exists:`, `if {var} does not exist:`.\n• **Скобки, отрицание `not` и булевые флаги:** `if ({a} is 1 or {b} is 2) and {c} => 10:`, `if not player is op:`, `if {enabled}:`.\n• **Перечисления через `or` / `and` в проверках цели:** `player has permission \"a\" or \"b\" or \"c\"`, `player doesn't have permission \"a\" or \"b\"`, `group \"vip\" has permission \"a\" or \"b\"`, `player has diamond or emerald`, `player is holding diamond_sword or iron_sword`, `player is in world \"overworld\" or \"lobby\"`, `player is in creative or spectator`, `player is sneaking or sprinting`.\n• Также исправлен алиас `elif <условие>:` в цепочках `if / else if / elif / else`.",
      en: "Global Skript-style natural comparison aliases and enhanced conditions (**v1.3.4**):\n• **Natural & symbolic comparisons:** `smaller/less than or equal [to]` (`<=`, `=<`, `at most`), `greater/larger/more than or equal [to]` (`>=`, `=>`, `at least`), `smaller/less than` (`<`, `below`, `under`), `greater/larger/more than` (`>`, `above`, `over`), `is [not] equal to` / `equals` / `does not equal` / `<>` (`is` / `is not`), including negated forms like `is not smaller than` (`>=`).\n• **Ranges & existence:** `if {lvl} is between 1 and 10:`, `if {lvl} is not between 5 and 15:`, `if {var} exists:`, `if {var} does not exist:`.\n• **Parentheses, `not` prefix & boolean flags:** `if ({a} is 1 or {b} is 2) and {c} => 10:`, `if not player is op:`, `if {enabled}:`.\n• **Chained `or` / `and` target checks:** `player has permission \"a\" or \"b\" or \"c\"`, `player doesn't have permission \"a\" or \"b\"`, `group \"vip\" has permission \"a\" or \"b\"`, `player has diamond or emerald`, `player is holding diamond_sword or iron_sword`, `player is in world \"overworld\" or \"lobby\"`, `player is in creative or spectator`, `player is sneaking or sprinting`.\n• Also fixes `elif <condition>:` in `if / else if / elif / else` chains."
    },
    example: {
      ru: `command /checkrole:
	trigger:
		if player has permission "alreadyhasrole.rp" or "alreadyhasrole.nonrp":
			send "&eУ вас уже есть активная роль!" to player
			stop
		if ({level::%player%} is greater than or equal to 5 or player is op) and {ban::%player%} does not exist:
			if {score::%player%} is between 10 and 100:
				send "&aДопуск одобрен!" to player
		elif {coins::%player%} => 500:
			send "&6Можно открыть за монеты!" to player`,
      en: `command /checkrole:
	trigger:
		if player has permission "alreadyhasrole.rp" or "alreadyhasrole.nonrp":
			send "&eYou already have an active role!" to player
			stop
		if ({level::%player%} is greater than or equal to 5 or player is op) and {ban::%player%} does not exist:
			if {score::%player%} is between 10 and 100:
				send "&aAccess granted!" to player
		elif {coins::%player%} => 500:
			send "&6Can be unlocked with coins!" to player`
    },
    since: "1.3.4", related: ["cond-compare","cond-shorthands","cond-permission","expr-timespan"]
  },
  {
    id: "struct-loop-inventory", category: "structures",
    name: {
      ru: "Цикл по инвентарю игрока (loop inventory, loop-item, loop-slot)",
      en: "Inventory Loop (loop inventory, loop-item, loop-slot)"
    },
    syntax: [
      "loop <target>'s inventory:",
      "loop [the] inventory of <target>:",
      "loop [all] items in|of <target>'s inventory:",
      "loop [all] slots in|of <target>'s inventory:",
      "loop-item | %loop-item% | loop-slot | %loop-slot%",
      "name|lore|amount|durability|type|nbt of loop-item   |   loop-item's name|lore"
    ],
    desc: {
      ru: "Перебирает предметы или все слоты в инвентаре игрока (основной инвентарь 0–35, броня 36–39, левая рука 40) (**v1.3.4**).\n• `loop player's inventory:` и `loop all items in player's inventory:` перебирают **все непустые** предметы.\n• `loop all slots of player's inventory:` перебирает **все 41 слот**, включая пустые (`minecraft:air`).\n• Внутри цикла доступны `loop-item` / `%loop-item%` (ID предмета), `loop-slot` / `%loop-slot%` (номер слота), `loop-value`, `loop-index`, `loop-number`, а при вложенных циклах — `loop-item-1`, `loop-slot-2` и т.д.\n• С `loop-item` работают свойства `name of loop-item`, `lore of loop-item`, `amount of loop-item`, `loop-item's name`, `nbt of loop-item`, а также удаление `remove loop-item from player's inventory` и паузы `wait`.",
      en: "Iterates over items or all slots in a player's inventory (main 0–35, armor 36–39, offhand 40) (**v1.3.4**).\n• `loop player's inventory:` and `loop all items in player's inventory:` iterate over **all non-empty** items.\n• `loop all slots of player's inventory:` iterates over **all 41 slots**, including empty ones (`minecraft:air`).\n• Inside the loop you can access `loop-item` / `%loop-item%` (item ID), `loop-slot` / `%loop-slot%` (slot index), `loop-value`, `loop-index`, `loop-number`, plus nested suffixes like `loop-item-1`, `loop-slot-2`.\n• Supports item expressions (`name of loop-item`, `lore of loop-item`, `amount of loop-item`, `loop-item's name`, `nbt of loop-item`), removal via `remove loop-item from player's inventory`, and `wait` inside the loop."
    },
    example: {
      ru: `command /clearcontraband <player>:
	trigger:
		loop arg-1's inventory:
			if loop-item is tnt or flint_and_steel:
				send "&cИзъят предмет %name of loop-item% (слот %loop-slot%)" to sender
				remove loop-item from arg-1's inventory`,
      en: `command /clearcontraband <player>:
	trigger:
		loop arg-1's inventory:
			if loop-item is tnt or flint_and_steel:
				send "&cConfiscated %name of loop-item% (slot %loop-slot%)" to sender
				remove loop-item from arg-1's inventory`
    },
    since: "1.3.4", related: ["struct-loop","eff-clear-inventory","eff-skript-setters"]
  },
  {
    id: "eff-skript-setters", category: "effects",
    name: {
      ru: "Skript-сеттеры, экипировка, имена в чате/TAB и списки (v1.3.4)",
      en: "Skript Setters, Equipment, Display/Tab Names & List Ops (v1.3.4)"
    },
    syntax: [
      "set <target>'s display name | tablist name to <text>   |   reset <target>'s display name | tablist name",
      "set <target>'s helmet|chestplate|leggings|boots|tool|offhand to <item> [named ...] [with lore ...]",
      "set <target>'s prefix|suffix|group|primary group to <text> [for <timespan>]",
      "set <target>'s gamemode|health|max health|food|flight mode|xp|scale|skin to <value>",
      "set {list::*} to \"a\", \"b\", \"c\"   |   set {a} and {b} to <value>   |   set {var} = <value>",
      "set {_item} to [N] <item> named \"...\" [with lore \"...\"]   |   set {_item}'s name|lore to \"...\"",
      "remove [all|N] <item> from <target>'s inventory   |   take [all|N] <item> from <target>",
      "add [N] <item> to <target>'s inventory   |   give [N] <item> [named ...] to <target>"
    ],
    desc: {
      ru: "Универсальная поддержка притяжательных форм `<target>'s ...` (для `player's`, `loop-player's`, `arg-1's`, `{_p}'s`, `sender's`, `targeted player's`) и классических Skript-эффектов (**v1.3.4**):\n• **Отображаемое имя и имя в TAB:** `set {_p}'s display name to \"&c[VIP] %{_p}%\"`, `set {_p}'s tablist name to \"&b[Role] %{_p}%\"`, сброс через `reset {_p}'s display name` / `reset tablist name of {_p}`.\n• **Броня и руки:** `set {_p}'s helmet|chestplate|leggings|boots|tool|offhand to ...` (поддерживаются `named`, `with lore`, `with nbt`), а также `set name of player's tool to \"...\"`.\n• **LuckPerms, масштаб, скины и характеристики:** `set {_p}'s prefix|suffix|group|primary group to ...`, `set {_p}'s food|flight mode|xp|scale|skin to ...`, `clear {_p}'s inventory`, `close {_p}'s inventory`, необязательный артикль `the` (`set the gamemode of ...`, `set the slot 0 of ...`).\n• **Переменные, списки и конструктор предметов:** `set {list::*} to \"a\", \"b\", \"c\"`, `set {a} and {b} to 0`, `delete {a} and {b}`, `set {x} = 10`, `set {_sword} to 1 diamond_sword named \"&cМеч\" with lore \"&7Легенда\"`, `set {_sword}'s name to \"&bНовый меч\"`.\n• **Инвентарь:** `remove [all|N] <item> from <target>'s inventory`, `take <item> from <target>`, `add <item> to <target>'s inventory`, `give [N] <item> [named ...] to <target>`.",
      en: "Universal possessive `<target>'s ...` support (works for `player's`, `loop-player's`, `arg-1's`, `{_p}'s`, `sender's`, `targeted player's`) and classic Skript effects (**v1.3.4**):\n• **Display & Tablist names:** `set {_p}'s display name to \"&c[VIP] %{_p}%\"`, `set {_p}'s tablist name to \"&b[Role] %{_p}%\"`, reset via `reset {_p}'s display name` / `reset tablist name of {_p}`.\n• **Armor & hand slots:** `set {_p}'s helmet|chestplate|leggings|boots|tool|offhand to ...` (supports `named`, `with lore`, `with nbt`), plus `set name of player's tool to \"...\"`.\n• **LuckPerms, scale, skins & stats:** `set {_p}'s prefix|suffix|group|primary group to ...`, `set {_p}'s food|flight mode|xp|scale|skin to ...`, `clear {_p}'s inventory`, `close {_p}'s inventory`, and optional `the` article (`set the gamemode of ...`, `set the slot 0 of ...`).\n• **Variables, lists & item builders:** `set {list::*} to \"a\", \"b\", \"c\"`, `set {a} and {b} to 0`, `delete {a} and {b}`, `set {x} = 10`, `set {_sword} to 1 diamond_sword named \"&cBlade\" with lore \"&7Legend\"`, `set {_sword}'s name to \"&bNew Blade\"`.\n• **Inventory helpers:** `remove [all|N] <item> from <target>'s inventory`, `take <item> from <target>`, `add <item> to <target>'s inventory`, `give [N] <item> [named ...] to <target>`."
    },
    example: {
      ru: `command /kitrole <player>:
	executable by: players, console
	trigger:
		set {_p} to arg-1
		clear {_p}'s inventory
		set {_p}'s display name to "&c[Офицер] %{_p}%"
		set {_p}'s tablist name to "&c[Офицер] %{_p}%"
		set {_p}'s prefix to "&c[Офицер] "
		set {_p}'s helmet to iron_helmet named "&bШлем офицера"
		set {_sword} to 1 iron_sword named "&eТабельный клинок" with lore "&7Выдан штабом"
		give {_sword} to {_p}
		set {roles::list::*} to "guard", "medic", "officer"
		set {kills::%{_p}%} and {deaths::%{_p}%} to 0`,
      en: `command /kitrole <player>:
	executable by: players, console
	trigger:
		set {_p} to arg-1
		clear {_p}'s inventory
		set {_p}'s display name to "&c[Officer] %{_p}%"
		set {_p}'s tablist name to "&c[Officer] %{_p}%"
		set {_p}'s prefix to "&c[Officer] "
		set {_p}'s helmet to iron_helmet named "&bOfficer Helmet"
		set {_sword} to 1 iron_sword named "&eService Blade" with lore "&7Issued by HQ"
		give {_sword} to {_p}
		set {roles::list::*} to "guard", "medic", "officer"
		set {kills::%{_p}%} and {deaths::%{_p}%} to 0`
    },
    since: "1.3.4", related: ["eff-give-item","eff-clear-inventory","eff-lp-prefix","eff-lp-group","struct-loop-inventory"]
  },
  {
    id: "event-player-anim", category: "events",
    name: {
      ru: "Старт, тик и окончание анимации игрока (PlayerAnimatorAPI)",
      en: "Player Animation Start, Tick & Finish (PlayerAnimatorAPI)"
    },
    syntax: [
      "on player animation start [of \"<id>\" [, \"<id2>\"]]:",
      "on player animation tick|playing|progress [of \"<id>\" [, \"<id2>\"]]:",
      "on player animation finish|end [of \"<id>\" [, \"<id2>\"]]:",
      "%animation%  %tick%  %elapsed%  %remaining%  %progress%  %percent%  %duration%  %speed%  %loop%  %next_animation%  %player%"
    ],
    desc: {
      ru: "Серверные события начала, каждого тика воспроизведения и точного окончания анимаций **PlayerAnimatorAPI** (**v1.3.5**, тик-событие в **v1.5.7**):\n• **Фильтрация:** можно слушать все анимации (`on player animation start:` / `tick:` / `finish:`) или конкретные (`of \"gecko:wave\"` либо список `of \"gecko:wave\", \"gecko:salute\"`; короткое имя `\"wave\"` совпадает с `\"gecko:wave\"`).\n• **Тиковое событие (`tick` / `playing` / `progress`):** срабатывает каждый серверный тик (20 Гц), пока анимация активно играет (включая зацикленные `LOOP`), передавая `%tick%`, `%elapsed%` / `%elapsed_ms%`, `%remaining%` / `%remaining_ms%`, `%progress%` (`0.0..1.0`) и `%percent%` (`0..100`). Если ни один скрипт не подписан на `tick`, нагрузка равна нулю.\n• **Точное серверное отслеживание:** каждый тик проверяет реальную длительность из JSON (с учётом `speed`, режимов `ONCE` / `HOLD_LAST` / `LOOP`), а при наличии перехода `nextAnimation` автоматически вызывает `finish` для старой и `start` для следующей анимации.\n• **Плейсхолдеры:** `%animation%`, `%tick%`, `%elapsed%`, `%remaining%`, `%progress%`, `%percent%`, `%duration%`, `%duration_ms%`, `%speed%`, `%loop%`, `%next_animation%`, `player` / `%player%`.\n• Встроена защита от бесконечной рекурсии (до 8 вложенных запусков за один тик). Прямой запуск через сервер можно отменить в `start` до отправки клиенту; `tick`, `finish` и автоматическая цепочка `nextAnimation` только уведомляют.",
      en: "Server-side start, per-tick progress, and accurate finish events for **PlayerAnimatorAPI** animations (**v1.3.5**, tick event added in **v1.5.7**):\n• **Filtering:** listen globally (`on player animation start:` / `tick:` / `finish:`) or filter by one or more animation IDs (`of \"gecko:wave\"` or `of \"gecko:wave\", \"gecko:salute\"`; short names like `\"wave\"` also match `\"gecko:wave\"`).\n• **Per-tick playback event (`tick` / `playing` / `progress`):** fires every server tick (20 Hz) while the animation is actively playing (including `LOOP` clips), exposing `%tick%`, `%elapsed%` / `%elapsed_ms%`, `%remaining%` / `%remaining_ms%`, `%progress%` (`0.0..1.0`), and `%percent%` (`0..100`). Zero overhead when no scripts subscribe.\n• **Tick-accurate completion:** tracked every server tick using real JSON duration (accounting for `speed` and `ONCE` / `HOLD_LAST` / `LOOP` modes), automatically firing `finish` for the previous clip + `start` for the chained `nextAnimation`.\n• **Placeholders:** `%animation%`, `%tick%`, `%elapsed%`, `%remaining%`, `%progress%`, `%percent%`, `%duration%`, `%duration_ms%`, `%speed%`, `%loop%`, `%next_animation%`, `player` / `%player%`.\n• Built-in recursion guard (up to 8 nested triggers per tick). Cancel a direct server start in `start` before it reaches the client; `tick`, `finish`, and automatic `nextAnimation` chaining are notifications."
    },
    example: {
      ru: `# Реакция на старт, ход воспроизведения и окончание анимации игрока
on player animation start of "gecko:salute":
	play sound "minecraft:entity.experience_orb.pickup" to player
	send "&7[Анимация] Начата %animation% (%duration% сек.)" to player

on player animation tick of "gecko:salute":
	send action bar "&b%animation%: &f%percent%% &7(тик %tick%)" to player

on player animation finish of "gecko:salute", "gecko:wave":
	send "&aАнимация %animation% завершена!" to player
	if "%next_animation%" is not "":
		send "&7Автопереход к: %next_animation%" to player`,
      en: `# React to PlayerAnimatorAPI start, per-tick progress & finish events
on player animation start of "gecko:salute":
	play sound "minecraft:entity.experience_orb.pickup" to player
	send "&7[Anim] Started %animation% (%duration%s)" to player

on player animation tick of "gecko:salute":
	send action bar "&b%animation%: &f%percent%% &7(tick %tick%)" to player

on player animation finish of "gecko:salute", "gecko:wave":
	send "&aAnimation %animation% finished!" to player
	if "%next_animation%" is not "":
		send "&7Transitioning to: %next_animation%" to player`
    },
    since: "1.3.5", related: ["eff-cancel","cond-player-animation","eff-player-animation","studio-anim-editor","event-geo-anim"]
  },
  {
    id: "event-geo-anim", category: "events",
    name: {
      ru: "Старт, тик и окончание GeckoLib-анимаций (мобы, блоки, предметы, пропы)",
      en: "GeckoLib Animation Start, Tick & Finish (Entities, Blocks, Items, Props)"
    },
    syntax: [
      "on geo entity|mob animation start|tick|playing|finish|end [of \"<name>\" [, \"<name2>\"]]:",
      "on geo block animation start|tick|playing|finish|end [of \"<name>\" [, \"<name2>\"]]:",
      "on geo item animation start|tick|playing|finish|end [of \"<name>\" [, \"<name2>\"]]:",
      "on [geo] prop animation start|tick|playing|finish|end [of \"<name|slot:name>\" [, ...]]:",
      "event-entity | event-block | player | %animation% %tick% %elapsed% %remaining% %progress% %percent% %duration% %speed% %loop% %entity% %block% %item% %hand% %prop% %slot% %model%"
    ],
    desc: {
      ru: "Отдельные серверные события старта, каждого тика воспроизведения и окончания всех четырёх типов **GeckoLib**-анимаций (**v1.3.5**, тик-события и 3D-пропы добавлены в **v1.5.7**):\n• **3D-сущности и мобы (`on geo entity|mob animation start|tick|finish`):** срабатывают при `play geo animation`, на каждом тике проигрывания и при завершении клипа по `animation_length` из `.animation.json`. Доступны `event-entity`, `%entity%`, `%entity_uuid%`, `%animation%`, `%tick%`, `%elapsed%`, `%remaining%`, `%progress%`, `%percent%`, `%duration%`, `%speed%`, `%loop%`.\n• **3D-блоки (`on geo block animation start|tick|finish`):** срабатывают при `play [geo] block animation`, каждый тик пока анимация идёт (если блок сломан — трекер автоматически останавливается) и при завершении. Доступны `event-block`, `%block%`, `%x%`, `%y%`, `%z%`, `%world%`, `%animation%`, `%tick%`, `%progress%`, `%percent%`.\n• **3D-предметы (`on geo item animation start|tick|finish`):** срабатывают при `play [geo] item animation` и hold/release анимациях. Доступны `player`, `%item%`, `%hand%` (`mainhand`/`offhand`), `%animation%`, `%tick%`, `%progress%`, `%percent%`, `%duration%`.\n• **3D-пропы (`on [geo] prop animation start|tick|finish`, v1.5.7):** срабатывают для анимаций в `attach prop ... animation \"...\"` (на игроках и NPC, учитывают `anim_file`, `anim_speed` и `anim_mode`). Доступны `player` (если проп на игроке), `event-entity`, `%prop%` / `%slot%`, `%model%`, `%animation%`, `%tick%`, `%progress%`, `%percent%`. Фильтр `of` поддерживает как имя клипа (`\"spin\"`), так и `\"слот:клип\"` (`\"cap:spin\"`) или имя слота (`\"cap\"`).\n• Прямой запуск через сервер можно отменить в `start` до отправки клиенту; `tick` и `finish` только уведомляют.",
      en: "Dedicated server-side start, per-tick progress, and finish events for all four **GeckoLib** animation targets (**v1.3.5**, tick events and attached props added in **v1.5.7**):\n• **3D Entities & Mobs (`on geo entity|mob animation start|tick|finish`):** triggered by `play geo animation`, every server tick while playing, and on exact clip completion using `animation_length` from `.animation.json`. Exposes `event-entity`, `%entity%`, `%entity_uuid%`, `%animation%`, `%tick%`, `%elapsed%`, `%remaining%`, `%progress%`, `%percent%`, `%duration%`, `%speed%`, `%loop%`.\n• **3D Blocks (`on geo block animation start|tick|finish`):** triggered by `play [geo] block animation`, every tick while active (automatically cleans up if the block is broken), and on completion. Exposes `event-block`, `%block%`, `%x%`, `%y%`, `%z%`, `%world%`, `%animation%`, `%tick%`, `%progress%`, `%percent%`.\n• **3D Items (`on geo item animation start|tick|finish`):** triggered by `play [geo] item animation` and item hold/release animations. Exposes `player`, `%item%`, `%hand%` (`mainhand`/`offhand`), `%animation%`, `%tick%`, `%progress%`, `%percent%`, `%duration%`.\n• **3D Props (`on [geo] prop animation start|tick|finish`, v1.5.7):** triggered for `attach prop ... animation \"...\"` on players and NPCs (honoring `anim_file`, `anim_speed`, and `anim_mode`). Exposes `player` (when attached to a player), `event-entity`, `%prop%` / `%slot%`, `%model%`, `%animation%`, `%tick%`, `%progress%`, `%percent%`. The `of` filter accepts clip names (`\"spin\"`), `\"slot:clip\"` (`\"cap:spin\"`), or slot names (`\"cap\"`).\n• Cancel a direct server start in `start` before it reaches the client; `tick` and `finish` are notifications."
    },
    example: {
      ru: `# 1. 3D-блок: спавн частиц на середине анимации и переход в open_idle в конце
on geo block animation start of "open":
	play sound "minecraft:block.iron_door.open" at location of event-block

on geo block animation tick of "open":
	if %tick% is 10:
		spawn particle end_rod at location of event-block count 8 speed 0.04

on geo block animation finish of "open":
	play geo block animation "open_idle" at event-block loop

# 2. 3D-предмет в руке: шкала прогресса перезарядки
on geo item animation tick of "reload":
	send action bar "&eПерезарядка %item%: &f%percent%%" to player

on geo item animation finish of "reload":
	set {ammo::%player%} to 30
	send "&aОружие %item% (%hand%) перезаряжено!" to player

# 3. 3D-проп (attach prop): эффект пока крутится пропеллер
on geo prop animation tick of "cap:spin":
	if %tick% % 5 is 0:
		spawn particle cloud at player count 1 speed 0.01`,
      en: `# 1. 3D block: emit particles mid-animation and switch to open_idle on finish
on geo block animation start of "open":
	play sound "minecraft:block.iron_door.open" at location of event-block

on geo block animation tick of "open":
	if %tick% is 10:
		spawn particle end_rod at location of event-block count 8 speed 0.04

on geo block animation finish of "open":
	play geo block animation "open_idle" at event-block loop

# 2. 3D held item: live reload progress indicator
on geo item animation tick of "reload":
	send action bar "&eReloading %item%: &f%percent%%" to player

on geo item animation finish of "reload":
	set {ammo::%player%} to 30
	send "&aWeapon %item% (%hand%) reloaded!" to player

# 3. 3D attached prop: subtle wind puffs while propeller spins
on geo prop animation tick of "cap:spin":
	if %tick% % 5 is 0:
		spawn particle cloud at player count 1 speed 0.01`
    },
    since: "1.3.5", related: ["eff-cancel","cond-geo-animation","eff-geo-entity","eff-geo-item-block","eff-prop-attach","event-player-anim"]
  },
  {
    id: "cfg-resources-cache", category: "config",
    name: {
      ru: "Регистр ресурсов, очистка кэша серверов и шрифты GUI/HUD (v1.3.5)",
      en: "Resource Casing, Client Cache Cleanup & GUI/HUD Fonts (v1.3.5)"
    },
    syntax: [
      "scriptcraft/resources/assets/<ns>/...   (case-insensitive auto-normalization)",
      "scriptcraft/cache/assets/  &  scriptcraft/cache/fonts/   (auto-pruned on server join)",
      "play sound \"<ns>:<sound>\"  |  \"<ns>:sfx_%{var}%\"   (case-insensitive)"
    ],
    desc: {
      ru: "Исправления и улучшения подсистемы ресурсов, клиентского кэша и шрифтов (**v1.3.5**):\n• **Любой регистр имён файлов и ID:** файлы в `scriptcraft/resources/assets/**` теперь корректно индексируются, синхронизируются и находятся независимо от того, написаны они строчными или заглавными буквами (текстуры GUI/HUD, `.ogg`-звуки, модели `.geo.json`, анимации, скины, кастомные блоки и предметы). Также исправлен парсинг `play sound` для ID со строчными/смешанными буквами и плейсхолдерами `%{var}%`.\n• **Автоматическая очистка кэша чужих серверов при входе:** при подключении к серверу клиент сверяет `scriptcraft/cache/assets/` и `scriptcraft/cache/fonts/` с манифестом текущего сервера, удаляет все устаревшие файлы и пустые папки с других серверов, чистит `.sha1_cache.tsv`, `bindings.json` и сбрасывает текстурные/шрифтовые/3D-кэши в памяти (с перезагрузкой ресурспака, если были удалены блоки/модели/звуки).\n• **Изоляция шрифтов в редакторе GUI/HUD:** на мультиплеерном сервере выпадающий список шрифтов в Studio GUI/HUD Editor показывает **только ванильный шрифт и шрифты текущего сервера** (без утечки чужого кэша или локальной одиночной игры), а сам список получил прокрутку колесом мыши.",
      en: "Resource pipeline, client cache hygiene, and font picker fixes (**v1.3.5**):\n• **Case-insensitive resource filenames & IDs:** files under `scriptcraft/resources/assets/**` are now canonicalized, synced, and resolved regardless of lowercase or mixed-case naming across GUI/HUD textures, `.ogg` sounds, `.geo.json` models, animations, skins, and custom blocks/items. Also fixes `play sound` parsing for custom sound IDs and `%{var}%` placeholders.\n• **Automatic stale cache cleanup on server join:** when connecting to a server, the client reconciles `scriptcraft/cache/assets/` and `scriptcraft/cache/fonts/` against the current server's manifest, deleting all leftover files and empty folders from other servers, pruning `.sha1_cache.tsv` and `bindings.json`, invalidating in-memory texture/font/geo caches, and reloading resource packs if baked assets were pruned.\n• **Server-scoped GUI/HUD font picker:** on multiplayer servers, Studio GUI/HUD Editor strictly lists only the Vanilla font plus `.ttf`/`.otf` fonts synced by the current server (never leaking stale cached or local singleplayer fonts), with mouse-wheel scrolling and a scrollbar."
    },
    example: {
      ru: `# Ресурсы работают при любом регистре и с динамическими %{var}% плейсхолдерами
command /testfx <text>:
	trigger:
		play sound "umc:sfx_%arg-1%" to player
		open screen "Меню" to player:
			image "umc:textures/gui/banner.png" at 0 -20 size 180x48 anchor center
			text "&bЗаголовок" at 0 24 anchor center font "fonts/Montserrat-Bold.ttf" font_size 14 shadow`,
      en: `# Resources work regardless of filename casing and with dynamic %{var}% placeholders
command /testfx <text>:
	trigger:
		play sound "umc:sfx_%arg-1%" to player
		open screen "Menu" to player:
			image "umc:textures/gui/banner.png" at 0 -20 size 180x48 anchor center
			text "&bHeader" at 0 24 anchor center font "fonts/Montserrat-Bold.ttf" font_size 14 shadow`
    },
    since: "1.3.5", related: ["cfg-resourceCacheMode","cfg-syncResourcesToClients","res-auto-ogg-studio","gui-rich-colors","eff-sound","cmd-reload"]
  },
  {
    id: "screen-text-animations", category: "screen",
    name: {
      ru: "Текстовые анимации (печатание, волна, глитч...) и новые UI-эффекты (v1.3.6)",
      en: "Text Animations (Typewriter, Wave, Glitch...) & Extended UI Effects (v1.3.6)"
    },
    syntax: [
      "text|button|bar|slider|toggle|list ... text_anim typewriter|typewriter_cursor|decode|wave|rainbow|glitch|flicker|fade_chars [text_speed <0.1..5.0>] [text_loop]",
      "<element> ... hover_anim press|neon_border|scanline|heartbeat  |  enter_anim drop_in|rise_in|swing_in|glitch_in",
      "<element> ... idle_anim bob|heartbeat|neon_border|scanline|stripes|tilt_wave|blink  |  list_anim cascade|stagger_pop|scanline"
    ],
    desc: {
      ru: "Полноценная система анимаций самого текста и расширенный набор эффектов для GUI (`open screen`), HUD (`create hud`), 3D-экранов (`create world screen`) и редактора Studio GUI/HUD (**v1.3.6**):\n• **8 анимаций текста (`text_anim`):**\n  — `typewriter` / `typewriter_cursor` — печатающий текст по буквам (с мигающим курсором `|` в `typewriter_cursor`), идеально для диалогов, терминалов и списков;\n  — `decode` — матричное декодирование символов из случайного шума в финальную фразу;\n  — `wave` — плавная синусоидальная волна символов;\n  — `rainbow` — плавный радужный перелив каждой буквы;\n  — `glitch` — киберпанк-джиттер и случайные сбои символов;\n  — `flicker` — мерцание неоновой вывески;\n  — `fade_chars` — последовательное проявление букв по прозрачности.\n• **Управление скоростью и циклом:** `text_speed <0.1..5.0>` (по умолчанию `1.0`) и флаг `text_loop` для зацикливания `typewriter` / `decode` / `fade_chars`. Работает и на ванильных шрифтах Minecraft, и на кастомных `.ttf`/`.otf` с поддержкой `&`, `&#HEX` и `<rgb(...)>`!\n• **Поддержка в списках:** `text_anim` можно задать на весь `list`, на отдельную строку `row` или даже на конкретную колонку (`left_anim`, `mid_anim`, `right_anim`).\n• **Новые анимации элементов и списков:** `press`, `neon_border`, `scanline`, `heartbeat`, `drop_in`, `rise_in`, `swing_in`, `glitch_in`, `bob`, `stripes`, `tilt_wave`, `blink`, а для `list_anim` — `cascade`, `stagger_pop` и `scanline`.\n• **В Studio GUI/HUD Editor:** в инспекторе добавлено выпадающее меню **Текст** (`Text`) с живым анимированным превью при наведении, полями `Скор` (`Spd`), `Цикл` (`Loop`) и кнопкой перезапуска `▶`.",
      en: "Per-character text animation system and extended element/list animations for GUI (`open screen`), HUD (`create hud`), 3D World Screens (`create world screen`), and Studio GUI/HUD Editor (**v1.3.6**):\n• **8 Text Animations (`text_anim`):**\n  — `typewriter` / `typewriter_cursor` — letter-by-letter typing reveal (with blinking `|` caret in `typewriter_cursor`), ideal for dialogues, terminals, and list rows;\n  — `decode` — matrix-style character scramble decoding into the final text;\n  — `wave` — smooth sinusoidal per-glyph vertical wave;\n  — `rainbow` — flowing per-character rainbow spectrum;\n  — `glitch` — cyberpunk micro-jitter and glitch character flicks;\n  — `flicker` — neon sign brightness flicker;\n  — `fade_chars` — sequential per-character opacity fade-in.\n• **Speed & Looping:** tune playback via `text_speed <0.1..5.0>` (default `1.0`) and add `text_loop` to repeat `typewriter` / `decode` / `fade_chars`. Works identically on Vanilla Minecraft fonts and custom `.ttf`/`.otf` fonts with `&`, `&#HEX`, and `<rgb(...)>` colors!\n• **Full List Support:** set `text_anim` on the entire `list`, override per `row`, or target individual columns (`left_anim`, `mid_anim`, `right_anim`).\n• **New Element & List Animations:** `press`, `neon_border`, `scanline`, `heartbeat`, `drop_in`, `rise_in`, `swing_in`, `glitch_in`, `bob`, `stripes`, `tilt_wave`, `blink`, plus `list_anim` options `cascade`, `stagger_pop`, and `scanline`.\n• **Studio GUI/HUD Editor:** adds the **Text** animation dropdown with live hover preview, `Spd` field, `Loop` toggle, and `▶` replay button."
    },
    example: {
      ru: `# Терминал с печатающим текстом, неоновой рамкой, сканлайном и каскадным списком
command /terminal:
	trigger:
		open screen "SCP Терминал" to player:
			box at 0 0 size 260x170 anchor center color #E60B1019 border #FF38BDF8 radius 8 idle_anim scanline enter_anim drop_in
			text "&#38BDF8Инициализация протокола доступа..." at 0 -68 anchor center text_anim typewriter_cursor text_speed 1.2 shadow
			list vertical at 0 -4 size 236x84 anchor center row_height 20 spacing 3 list_anim cascade text_anim typewriter:
				row "&fСтатус реактора" mid "&aНОРМА" right "&b98%" mid_box #CC123524 mid_border #FF4CC38A right_anim wave
				row "&fСектор D" mid "&eТРЕВОГА" right "&cОШИБКА" mid_box #CC3B2B10 mid_border #FFF0B85B right_anim glitch
			button "&aПодтвердить" at 0 60 size 130x20 anchor center design nanovg hover_anim neon_border text_anim rainbow close`,
      en: `# Terminal screen with typewriter text, neon border, scanline, and cascading list
command /terminal:
	trigger:
		open screen "SCP Terminal" to player:
			box at 0 0 size 260x170 anchor center color #E60B1019 border #FF38BDF8 radius 8 idle_anim scanline enter_anim drop_in
			text "&#38BDF8Initializing access protocol..." at 0 -68 anchor center text_anim typewriter_cursor text_speed 1.2 shadow
			list vertical at 0 -4 size 236x84 anchor center row_height 20 spacing 3 list_anim cascade text_anim typewriter:
				row "&fReactor Status" mid "&aNORMAL" right "&b98%" mid_box #CC123524 mid_border #FF4CC38A right_anim wave
				row "&fSector D" mid "&eALERT" right "&cERROR" mid_box #CC3B2B10 mid_border #FFF0B85B right_anim glitch
			button "&aConfirm" at 0 60 size 130x20 anchor center design nanovg hover_anim neon_border text_anim rainbow close`
    },
    since: "1.3.6", related: ["screen-ui-animations","screen-list-row-boxes","screen-gui-builder","screen-world-3d"]
  },
  {
    id: "screen-list-row-boxes", category: "screen",
    name: {
      ru: "Конструктор строк списка: 3 колонки, боксы и кастомные 3D/UI суб-виджеты (v1.3.7)",
      en: "List Row Designer: 3 Columns, Boxes & Custom 3D/UI Sub-Widgets (v1.3.7)"
    },
    syntax: [
      "row \"<left>\" [mid \"<center>\"] [right \"<right>\"] [row_bg #hex] [row_grad #hex] [row_border #hex] [row_radius <N>] [row_accent #hex] [row_hover #hex] [text_anim <anim> [text_speed <S>] [text_loop]] [:]",
      "row ... [left_box [#hex]] [left_bg #hex] [left_border #hex] [left_radius <N>] [left_pad <N>] [left_color #hex] [left_anim <anim>]",
      "row ... [mid_box [#hex]] [mid_bg #hex] [mid_border #hex] [mid_radius <N>] [mid_pad <N>] [mid_color #hex] [mid_anim <anim>]",
      "row ... [right_box [#hex]] [right_bg #hex] [right_border #hex] [right_radius <N>] [right_pad <N>] [right_color #hex] [right_anim <anim>]",
      "    box at <X> <Y> size <W>x<H> [color #hex] [border #hex] [radius <N>]",
      "    text \"<text>\" at <X> <Y> [color #hex] [scale <S>] [text_anim <anim>]",
      "    image \"<ns:path.png>\" at <X> <Y> size <W>x<H> [color #hex]",
      "    item <item_id> at <X> <Y> [scale <S>]",
      "    player [\"<name|%player%|%loop-value%>\"] at <X> <Y> size <W>x<H> [scale <S>] [spin <deg/s>] [look_cursor]",
      "    entity \"<entity_id>\" at <X> <Y> size <W>x<H> [scale <S>] [spin <deg/s>] [look_cursor]",
      "    bar \"<cur>/<max>\" at <X> <Y> size <W>x<H> [color #hex] [bg #hex] [radius <N>]"
    ],
    desc: {
      ru: "Гибкая индивидуальная стилизация каждой строки `list`, независимые боксы 3 колонок (**v1.3.6**) и произвольные вложенные суб-виджеты прямо внутри строки (**v1.3.7**):\n• **3 независимые колонки:** левый основной текст (`row \"...\"`), центральная колонка (`mid \"...\"` / `center_text`, с плейсхолдерами `%player%`, `%loop-value%`, `%{var}%`) и правая колонка (`right \"...\"`).\n• **Индивидуальный визуал самой строки:** `row_bg` (фон), `row_grad` (градиент), `row_border` (рамка), `row_radius` (`0..24`), `row_accent` (полоса слева), `row_hover` (подсветка при наведении) и `text_anim` / `text_speed` / `text_loop`.\n• **Боксы колонок (`left_*`, `mid_*`, `right_*`):** `left_box` / `mid_box` / `right_box`, `*_bg`, `*_border`, `*_radius`, `*_pad`, `*_color`, `*_anim`.\n• **Произвольные суб-виджеты внутри строки (v1.3.7):** поставьте `:` в конце строки `row ...:` и добавьте с отступом любые элементы с координатами относительно самой строки — `box` (декоративные плашки/карточки), `text` (тексты с масштабом и `text_anim`), `image` (текстуры), `item` (иконки предметов), живые 3D-модели `player` и `entity` с плавным автовращением (`spin <град/сек>`) или слежением за курсором (`look_cursor`), а также мини-шкалы `bar \"75/100\"`. Все строковые поля поддерживают плейсхолдеры (`%player%`, `%loop-value%`, `%{var}%`) даже внутри `list from {var::*}:`!\n• **5-вкладочный «Конструктор строк списка» в Studio GUI/HUD Editor (v1.3.7):** плавающее окно с живым превью строки (виджеты можно **перетаскивать мышью** прямо по превью!), 5 вкладок (`Строка` / `Лево` / `Центр` / `Право` / `Видж.`), быстрые кнопки `+Box`, `+Txt`, `+Img`, `+Item`, `+3D Plr`, `+3D Ent`, `+Bar`, интеграция палитры NanoVG и «✦ Применить стиль ко всем строкам».",
      en: "Per-row visual customization for `list` entries, independent column boxes across 3 columns (**v1.3.6**), and arbitrary child sub-widgets placed directly inside any row (**v1.3.7**):\n• **3 Independent Columns:** primary left text (`row \"...\"`), centered column (`mid \"...\"` / `center_text`, supporting `%player%`, `%loop-value%`, `%{var}%`), and right text (`right \"...\"`).\n• **Per-Row Visual Styling:** `row_bg` (background), `row_grad` (gradient), `row_border` (border), `row_radius` (`0..24`), `row_accent` (left accent bar), `row_hover` (custom hover color), plus per-row `text_anim` / `text_speed` / `text_loop`.\n• **Column Boxes (`left_*`, `mid_*`, `right_*`):** `left_box` / `mid_box` / `right_box`, `*_bg`, `*_border`, `*_radius`, `*_pad`, `*_color`, `*_anim`.\n• **Custom Child Sub-Widgets Inside Rows (v1.3.7):** end a row with `:` (`row ...:`) and indent arbitrary row-relative widgets — `box` (custom decorative panels/badges), `text` (styled/scaled text with `text_anim`), `image` (textures), `item` (item icons), live 3D `player` and `entity` models with continuous rotation (`spin <deg/s>`) or mouse tracking (`look_cursor`), and mini progress bars (`bar \"75/100\"`). Every widget value supports placeholders (`%player%`, `%loop-value%`, `%{var}%`) including inside dynamic `list from {var::*}:` lists!\n• **5-Tab List Row Designer in Studio GUI/HUD Editor (v1.3.7):** interactive modal with a live row preview where you can **drag widgets directly with the mouse**, 5 tabs (`Row` / `Left` / `Mid` / `Right` / `Widgets`), quick add buttons (`+Box`, `+Txt`, `+Img`, `+Item`, `+3D Plr`, `+3D Ent`, `+Bar`), NanoVG color picker integration, and «✦ Apply style to all rows»."
    },
    example: {
      ru: `# Карточки ролей с вращающейся 3D-моделью, кастомным боксом и HP-баром внутри строки списка
command /roles_cards:
	trigger:
		open screen "Выбор персонажа" to player:
			list vertical at 0 0 size 300x156 anchor center row_height 38 spacing 5 list_anim glide:
				row "       &f&lОхранник" mid "&bКомплекс" right "&a120 ⛁" row_bg #CC141E30 row_grad #CC0B111C row_border #FF38BDF8 row_radius 6 row_accent #FF38BDF8 mid_box #CC1E293B mid_border #FF38BDF8 right_box #CC123524 right_border #FF4CC38A keep open:
					box at 6 4 size 28x30 color #990B1120 border #FF38BDF8 radius 5
					player "%player%" at 7 4 size 26x30 scale 1.0 spin 55
					bar "85/100" at 42 26 size 90x5 color #FF22C55E bg #CC0B1120 radius 3
				row "       &e&lМутант" mid "&cСектор D" right "&6Босс" row_bg #CC1F1418 row_border #FFEF4444 row_radius 6 row_accent #FFEF4444 keep open:
					entity "minecraft:zombie" at 7 4 size 26x30 scale 0.95 look_cursor
					text "&cОПАСНО" at 42 24 color #FFF87171 scale 0.8 text_anim glitch`,
      en: `# Character cards with spinning 3D model, custom box, and HP bar directly inside list rows
command /roles_cards:
	trigger:
		open screen "Select Character" to player:
			list vertical at 0 0 size 300x156 anchor center row_height 38 spacing 5 list_anim glide:
				row "       &f&lSecurity Guard" mid "&bFacility" right "&a120 ⛁" row_bg #CC141E30 row_grad #CC0B111C row_border #FF38BDF8 row_radius 6 row_accent #FF38BDF8 mid_box #CC1E293B mid_border #FF38BDF8 right_box #CC123524 right_border #FF4CC38A keep open:
					box at 6 4 size 28x30 color #990B1120 border #FF38BDF8 radius 5
					player "%player%" at 7 4 size 26x30 scale 1.0 spin 55
					bar "85/100" at 42 26 size 90x5 color #FF22C55E bg #CC0B1120 radius 3
				row "       &e&lMutant" mid "&cSector D" right "&6Boss" row_bg #CC1F1418 row_border #FFEF4444 row_radius 6 row_accent #FFEF4444 keep open:
					entity "minecraft:zombie" at 7 4 size 26x30 scale 0.95 look_cursor
					text "&cDANGER" at 42 24 color #FFF87171 scale 0.8 text_anim glitch`
    },
    since: "1.3.7", related: ["screen-list","screen-text-animations","screen-gui-builder","screen-ui-animations"]
  },
  {
    id: "studio-3d-json-models", category: "commands",
    name: {
      ru: "Умные JSON-кнопки и 3D-просмотр Minecraft JSON-моделей в Studio (v1.3.6)",
      en: "Smart JSON Buttons & 3D Minecraft JSON Model Viewer in Studio (v1.3.6)"
    },
    syntax: [
      "Studio (F3 + ~) -> Explorer -> [◈ 3D Model]  (.geo.json & Minecraft JSON models)",
      "Studio (F3 + ~) -> Explorer -> [✦ 3D Anim]   (player animation JSON files only)"
    ],
    desc: {
      ru: "Точная классификация JSON-файлов и полноценный 3D-просмотр обычных моделей Minecraft прямо в **ScriptCraft Studio** (**v1.3.6**):\n• **Умные кнопки без ложных срабатываний:** Studio анализирует реальную структуру JSON (кэшируется по `mtime` и `editStamp`). Кнопка **3D Аниматор (`✦`)** в проводнике, верхней панели и контекстном меню появляется **только** на файлах с реальными анимациями игрока (Emotecraft / PlayerAnimator / канальный формат) и больше не отображается на `sounds.json`, `lang/*.json`, `blockstates`, рецептах или `variables.json`.\n• **Кнопка «◈ 3D Модель» для всех 3D JSON-моделей:** аналогично появляется для файлов, содержащих 3D-модель — как GeckoLib `.geo.json`, так и обычные Minecraft / Blockbench JSON-модели.\n• **Полноценный 3D-рендер Minecraft JSON-моделей (`models/block/*.json`, `models/item/*.json`):** поддерживает массив `elements` (`from`/`to`, `rotation` с `origin`/`axis`/`angle`/`rescale`, `faces`, `uv` и поворот UV), рекурсивное наследование `parent` (включая ванильные `block/cube_all`, `item/generated`, `item/handheld`), подстановку `#ключ` текстур из кэша сервера, `resources/` и ванильного Minecraft, клик-выбор отдельных кубов с координатами Blockbench и копирование `hitbox` в 1 клик.",
      en: "Content-aware JSON asset classification and full 3D preview for standard Minecraft JSON models inside **ScriptCraft Studio** (**v1.3.6**):\n• **Smart Context Buttons (Zero False Positives):** Studio inspects real JSON contents (cached by `mtime` and `editStamp`). The **3D Animator (`✦`)** button in the explorer, toolbar, and right-click menu now appears **only** on files containing actual player animations (Emotecraft / PlayerAnimator / channel format) — never on `sounds.json`, `lang/*.json`, `blockstates`, recipes, or `variables.json`.\n• **Dedicated «◈ 3D Model» Button:** appears strictly on files that actually define a 3D model — both GeckoLib `.geo.json` and standard Minecraft / Blockbench JSON models.\n• **Full Minecraft JSON Model 3D Viewer (`models/block/*.json`, `models/item/*.json`):** renders `elements` (`from`/`to`, `rotation` with `origin`/`axis`/`angle`/`rescale`, `faces`, `uv` & UV rotation), recursive `parent` chains (including vanilla `block/cube_all`, `item/generated`, `item/handheld`), `#key` texture resolution from server cache, `resources/`, and vanilla Minecraft assets, plus interactive cube click-picking with Blockbench coordinates and 1-click `hitbox` copy."
    },
    example: {
      ru: `# Откройте любой .json в проводнике Studio (F3 + ~):
# 1) assets/mymod/models/block/terminal.json  -> покажет кнопку [◈ 3D Модель]
# 2) assets/mymod/models/item/keycard.json    -> покажет кнопку [◈ 3D Модель] (item/generated)
# 3) assets/mymod/geo/scp_door.geo.json       -> покажет кнопку [◈ 3D Модель] (GeckoLib)
# 4) assets/mymod/player_animation/wave.json  -> покажет кнопку [✦ 3D Аниматор]
# 5) assets/mymod/sounds.json / ru_ru.json    -> открывается чистым кодом без лишних 3D-кнопок`,
      en: `# Open any .json in Studio Explorer (F3 + ~):
# 1) assets/mymod/models/block/terminal.json  -> shows [◈ 3D Model] preview button
# 2) assets/mymod/models/item/keycard.json    -> shows [◈ 3D Model] preview button (item/generated)
# 3) assets/mymod/geo/scp_door.geo.json       -> shows [◈ 3D Model] preview button (GeckoLib)
# 4) assets/mymod/player_animation/wave.json  -> shows [✦ 3D Animator] button
# 5) assets/mymod/sounds.json / en_us.json    -> opens cleanly as JSON with no false 3D buttons`
    },
    since: "1.3.6", related: ["studio-anim-editor","struct-define-block","struct-define-item","eff-geo-entity"]
  },
  {
    id: "studio-v137-nanovg-ux", category: "commands",
    name: {
      ru: "NanoVG-дизайн Studio, браузерные вкладки, проводник и поиск по вкладкам (v1.3.7)",
      en: "NanoVG Studio Redesign, Browser Tabs, Explorer & Cross-Tab Search (v1.3.7)"
    },
    syntax: [
      "Studio (F3 + `) -> Reload -> This script  (or ↻ toolbar button)",
      "Studio (F3 + `) -> Settings -> Auto-reload on save  (ON / OFF)",
      "Studio (F3 + `) -> Ctrl+F / Ctrl+H -> [File | All tabs]"
    ],
    desc: {
      ru: "Масштабное визуальное и UX-обновление всей **ScriptCraft Studio** и редактора GUI/HUD (**v1.3.7**):\n• **NanoVG-дизайн и плавные анимации всей Studio:** скруглённые градиентные панели, мягкие тени, тумблеры и слайдеры NanoVG в редакторе кода, настройках, GUI/HUD-доках, 3D-аниматоре, 3D-просмотрщике моделей и аудиоплеере; обновлённый логотип **ScriptCraft** в левом верхнем углу с иконкой.\n• **Переработанные 3 панели GUI/HUD-редактора (Элементы / Слои / Свойства):**\n  — **Элементы (`Elements`):** мгновенный поиск, фильтр категорий и 2-колоночные икон-тайлы по секциям `БАЗОВЫЕ` / `ВИДЖЕТЫ` / `СЛОЖНЫЕ` + сворачиваемый блок настроек экрана.\n  — **Слои (`Layers`):** компактные Z-пилюли (`Все`, `0`, `1`, `2`...), скруглённые карточки с **drag-and-drop перестановкой мышью (`⋮⋮`)**, цветными бейджами `L0`/`L1`/`L2` (ЛКМ `+1`, ПКМ `-1`), глазом, замком и нижней панелью (`+Дуб` / `Удал` / `↑Выше` / `↓Ниже`).\n  — **Свойства (`Properties`):** 4 сфокусированные вкладки (`Макет` / `Стиль` / `Аним` / `Действ`), карточка `Трансформ` с визуальным 3×3 якорем рядом с `X/Y/W/H`, карточка `Оформление` с живыми свотчами `Цвет / Град / Рамка` рядом с `Radius` и `Blur`, и аккордеон `Анимации` с зелёными точками статуса и инлайн-пилюлями силы (`x1.2`).\n• **Браузерные вкладки сверху:** автоматическое плавное сужение при большом числе открытых файлов, перетаскивание вкладок мышью между собой, закрытие вкладки средней кнопкой мыши (СКМ), плавная прокрутка колесом мыши и горизонтальный слайдер.\n• **Новые названия и быстрая перезагрузка:** вкладка «Анимация игрока» переименована в **Анимация** (`Animation`). В меню `Перезагрузить` добавлен пункт **Этот скрипт** (`This script`) + кнопка `↻` в тулбаре для моментального релоада текущей открытой вкладки.\n• **Тумблер авто-перезагрузки при сохранении:** в Настройках Studio появился переключатель **Авто-перезагрузка** (`Auto-reload`, включён по умолчанию) — при отключении `Ctrl+S` сохраняет файл на сервер без мгновенного перезапуска скрипта.\n• **Улучшенный проводник:** добавлен вертикальный слайдер прокрутки, исправлен **Режим сетки** (больше не сбрасывается в дерево при открытии папок, добавлена плитка возврата `← ..`), а при перетаскивании файлов появляется верхняя панель родительских папок (`[📁 Корень] [resources] [assets] ...`), позволяющая легко вытаскивать файлы из вложенных папок вроде `textures/item` в корень.\n• **Поиск и замена по всем открытым вкладкам:** в панели `Ctrl+F` / `Ctrl+H` появился переключатель области `Файл` / `Все вкладки` (`File` / `All tabs`) со сквозной навигацией и заменой во всех открытых вкладках.\n• **Исправления GUI/HUD Editor:** `bg none` у поля ввода `input` больше не откатывается к цветному фону при переоткрытии редактора; строки списка (`list` / `list from`) больше не пропадают при сохранении и переключении вкладок.",
      en: "Major visual and workflow overhaul across **ScriptCraft Studio** and the GUI/HUD Editor (**v1.3.7**):\n• **Studio-Wide NanoVG Design & Animations:** rounded gradient panels, drop shadows, animated NanoVG pill toggles and sliders across the code editor, settings, GUI/HUD docks, 3D animator, 3D model viewer, and audio player; styled top-left **ScriptCraft** title badge keeping its icon.\n• **Redesigned 3-Panel GUI/HUD Layout (Elements / Layers / Properties):**\n  — **Elements:** instant search bar, category filter, and 2-column vector icon tiles grouped under `BASIC` / `WIDGETS` / `RICH` plus a collapsible screen settings card.\n  — **Layers:** compact Z-layer filter pills (`All`, `0`, `1`, `2`...), rounded layer cards with **mouse drag-and-drop reordering (`⋮⋮`)**, color-coded `L0`/`L1`/`L2` depth badges (LMB `+1`, RMB `-1`), visibility/lock toggles, and a docked bottom action bar (`+ Dup` / `Delete` / `↑ Up` / `↓ Down`).\n  — **Properties:** 4 focused sub-tabs (`Layout` / `Style` / `Anim` / `Action`), `Transform` card with a visual 3×3 anchor grid beside `X/Y/W/H`, `Style` card with live `Fill / Grad / Border` swatches next to `Radius` & `Blur`, and an `Animations` accordion with live status dots and inline per-animation strength pills (`x1.2`).\n• **Browser-Style Tab Bar:** tabs smoothly shrink when many files are open, support drag-to-reorder, middle-click (MMB) close, smooth mouse-wheel scrolling, and a draggable horizontal scrollbar slider.\n• **Cleaner Naming & Single-Script Reload:** renamed `Player Animation` tab to **Animation**. Added **This script** under `Reload` plus a quick `↻` toolbar button to reload only the currently active script tab.\n• **Auto-Reload on Save Toggle:** added an **Auto-reload** switch in Studio Settings (enabled by default); disabling it lets `Ctrl+S` save edits without triggering an immediate server reload.\n• **Explorer Upgrades:** added a draggable vertical scrollbar slider, fixed **Grid Mode** so opening folders stays in grid view (with a `← ..` back tile), and added a glowing ancestor/root drop bar (`[📁 Root] [resources] [assets] ...`) during drag-and-drop so moving files out of single-child folders like `textures/item` to parent/root is effortless.\n• **Cross-Tab Find & Replace:** `Ctrl+F` / `Ctrl+H` now features a `File` / `All tabs` scope toggle with cross-tab match counts, next/prev jumping across tabs, and replace/replace-all across every open tab.\n• **GUI/HUD Editor Fixes:** `input` elements with `bg none` keep their transparent background after saving and reopening the editor; list rows (`list` and `list from`) are preserved reliably across saves and tab switches."
    },
    example: {
      ru: `# Быстрые действия в ScriptCraft Studio v1.3.7 (F3 + ~):
# 1) Наведите курсор на вкладки -> крутите колёсико мыши или тяните вкладку для смены порядка, СКМ — закрыть
# 2) Ctrl+F / Ctrl+H -> нажмите [Все вкладки] для поиска и замены сразу по всем открытым скриптам
# 3) Настройки (⚙) -> [Авто-перезагрузка: ВКЛ/ВЫКЛ] — сохранение по Ctrl+S с релоадом или без
# 4) Проводник -> [▦ Сетка] сохраняется при входе в папки; при перетаскивании бросайте файл на верхнюю полосу папок`,
      en: `# Quick workflow tips in ScriptCraft Studio v1.3.7 (F3 + ~):
# 1) Hover the tab bar -> scroll smoothly with mouse wheel, drag tabs to reorder, middle-click to close
# 2) Ctrl+F / Ctrl+H -> toggle [All tabs] to search and replace across every open script tab
# 3) Settings (⚙) -> toggle [Auto-reload: ON/OFF] to control whether Ctrl+S reloads immediately
# 4) Explorer -> [▦ Grid] persists when entering folders; drag files onto the top ancestor/root bar to move up`
    },
    since: "1.3.7", related: ["screen-list-row-boxes","screen-ui-animations","studio-3d-json-models","screen-gui-builder"]
  },
  {
    id: "event-resource-download-reload", category: "events",
    name: {
      ru: "События скачивания ресурсов и перезагрузки ресурспаков Minecraft",
      en: "Resource Download & Minecraft Resource Pack Reload Events"
    },
    syntax: [
      "on resource download start:",
      "on resource download:   |   on resource download progress:",
      "on resource download finish:",
      "on resource reload start:",
      "on resource reload:   |   on resource reload progress:",
      "on resource reload finish:"
    ],
    desc: {
      ru: "Отслеживают на сервере полный цикл загрузки серверных ресурсов ScriptCraft и перезагрузки ресурспаков клиента Minecraft (**v1.3.9**):\n• **Скачивание (`on resource download start` / `progress` / `finish`):** срабатывают, когда клиент начинает скачивать новые или изменённые файлы с сервера, в процессе скачивания (~8–10 раз/сек с защитой от спама) и сразу после завершения записи всех файлов в кэш. Доступны `%percent%`, `%downloaded%`, `%remaining%`, `%total%`, `%downloaded_mb%`, `%total_mb%`, `%remaining_mb%`, `%file%`, `%file_name%`.\n• **Перезагрузка Minecraft (`on resource reload start` / `progress` / `finish`):** срабатывают, когда на клиенте игрока запускается, идёт и завершается экран перезагрузки ресурспаков Minecraft (`LoadingOverlay`) — как от ScriptCraft (`%reload_source%` = `scriptcraft`), так и от ручного `F3+T` или меню ресурспаков (`%reload_source%` = `vanilla`). Доступны `%percent%`, `%reload_percent%`, `%reload_source%`.\n• **Кастомный экран загрузки поверх Mojang:** элементы HUD со слоем `layer >= 100` и модификатором `box fullscreen` рисуются прямо поверх `LoadingOverlay` (стандартного красного экрана перезагрузки Minecraft), а клиентские источники `client_download_percent` / `client_reload_percent` / `client_loading_percent` обновляют полосу прогресса на 60–240 FPS!",
      en: "Server-side lifecycle events tracking ScriptCraft asset downloads and Minecraft client resource pack reloads (**v1.3.9**):\n• **Asset Download (`on resource download start` / `progress` / `finish`):** fires when a client begins downloading missing/updated server files, periodically while downloading (~8–10 Hz throttled), and as soon as all files finish writing to cache. Provides `%percent%`, `%downloaded%`, `%remaining%`, `%total%`, `%downloaded_mb%`, `%total_mb%`, `%remaining_mb%`, `%file%`, `%file_name%`.\n• **Minecraft Resource Reload (`on resource reload start` / `progress` / `finish`):** fires when the player's Minecraft client starts, progresses through, and finishes its `LoadingOverlay` resource pack reload — both ScriptCraft-triggered (`%reload_source%` = `scriptcraft`) and manual `F3+T` / Resource Packs menu reloads (`%reload_source%` = `vanilla`). Provides `%percent%`, `%reload_percent%`, `%reload_source%`.\n• **Custom Loading Screen Above Mojang Reload:** HUD elements with `layer >= 100` and `box fullscreen` render directly on top of Minecraft's `LoadingOverlay`, while client sources `client_download_percent` / `client_reload_percent` / `client_loading_percent` animate progress bars smoothly at 60–240 FPS!"
    },
    example: {
      ru: `# Свой HUD/ActionBar прогресса скачивания и перезагрузки ресурсов
on resource download start:
	send "&eНачинается загрузка ресурсов сервера (&f%total% файлов, %total_mb% МБ&e)..." to player

on resource download:
	send action bar "&bЗагрузка: &f%percent%% &7(%downloaded%/%total%, осталось %remaining%) &8· &7%file_name%" to player

on resource download finish:
	send "&aВсе ресурсы скачаны (%total% файлов)! Применяем в игре..." to player

on resource reload start:
	send action bar "&eПерезагрузка ресурсов Minecraft (%reload_source%)..." to player

on resource reload:
	send action bar "&eПрименение ресурсов: &f%reload_percent%%" to player

on resource reload finish:
	send "&aРесурсы полностью применены! Добро пожаловать!" to player`,
      en: `# Custom ActionBar progress for resource downloading and Minecraft resource pack reload
on resource download start:
	send "&eDownloading server resources (&f%total% files, %total_mb% MB&e)..." to player

on resource download:
	send action bar "&bDownloading: &f%percent%% &7(%downloaded%/%total%, %remaining% left) &8· &7%file_name%" to player

on resource download finish:
	send "&aAll resources downloaded (%total% files)! Applying..." to player

on resource reload start:
	send action bar "&eReloading Minecraft resources (%reload_source%)..." to player

on resource reload:
	send action bar "&eApplying resources: &f%reload_percent%%" to player

on resource reload finish:
	send "&aResources ready! Welcome!" to player`
    },
    since: "1.3.9", related: ["expr-resource-download-reload", "cond-resource-state", "cfg-syncResourcesToClients"]
  },
  {
    id: "expr-resource-download-reload", category: "expressions",
    name: {
      ru: "Выражения прогресса скачивания и перезагрузки ресурсов",
      en: "Resource Download & Reload Progress Expressions"
    },
    syntax: [
      "download percent [of <player>]   |   resource download progress [of <player>]",
      "downloaded files [of <player>]   |   remaining files [of <player>]   |   total files [of <player>]",
      "current download file [of <player>]   |   current download file name [of <player>]",
      "downloaded bytes [of <player>]   |   total download bytes [of <player>]   |   remaining download bytes [of <player>]",
      "downloaded mb [of <player>]   |   total download mb [of <player>]   |   remaining download mb [of <player>]",
      "reload percent [of <player>]   |   resource reload source [of <player>]",
      "server resource count   |   server resource size"
    ],
    desc: {
      ru: "Возвращают живую телеметрию скачивания и перезагрузки ресурсов для любого игрока в **любом месте скрипта** (работают три формы: `download percent of player`, `player's download percent` и короткая `download percent` внутри событий игрока):\n• **Скачивание:** процент (`0..100`), кол-во скачанных (`downloaded files`), оставшихся (`remaining files` / `remaining download files`) и всего (`total files`) файлов, текущий файл (`current download file` — полный путь, `current download file name` — короткое имя файла), а также объём в байтах и МБ (`downloaded/total/remaining bytes|mb`).\n• **Перезагрузка Minecraft:** `reload percent` (`0..100`) и `reload source` (`scriptcraft` или `vanilla`).\n• **Общая статистика сервера:** `server resource count` (сколько файлов в индексе) и `server resource size` (общий вес ресурсов сервера в МБ).",
      en: "Returns live download and resource-pack reload telemetry for any player anywhere in scripts (supports `download percent of player`, `player's download percent`, and standalone `download percent` in player contexts):\n• **Download metrics:** percentage (`0..100`), `downloaded files`, `remaining files` / `remaining download files`, `total files`, `current download file` (full path), `current download file name` (basename), plus byte/MB counters (`downloaded/total/remaining bytes|mb`).\n• **Minecraft Reload metrics:** `reload percent` (`0..100`) and `reload source` (`scriptcraft` or `vanilla`).\n• **Server-wide totals:** `server resource count` (indexed file count) and `server resource size` (total asset size in MB)."
    },
    example: {
      ru: `command /resstatus [player]:
	trigger:
		set {_p} to arg-1
		if {_p} is not set:
			set {_p} to player
		send "&6=== Ресурсы игрока %{_p}% ===" to player
		send "&7Скачивание: &b%download percent of {_p}%% &7(%downloaded files of {_p}%/%total files of {_p}%, осталось %remaining files of {_p}%)" to player
		send "&7Текущий файл: &f%current download file of {_p}% &8(%downloaded mb of {_p}% / %total download mb of {_p}% МБ)" to player
		send "&7Перезагрузка MC: &e%reload percent of {_p}%% &8(источник: %reload source of {_p}%)" to player
		send "&7Всего на сервере: &a%server resource count% файлов (%server resource size% МБ)" to player`,
      en: `command /resstatus [player]:
	trigger:
		set {_p} to arg-1
		if {_p} is not set:
			set {_p} to player
		send "&6=== Resource Status for %{_p}% ===" to player
		send "&7Download: &b%download percent of {_p}%% &7(%downloaded files of {_p}%/%total files of {_p}%, %remaining files of {_p}% left)" to player
		send "&7Current file: &f%current download file of {_p}% &8(%downloaded mb of {_p}% / %total download mb of {_p}% MB)" to player
		send "&7MC Reload: &e%reload percent of {_p}%% &8(source: %reload source of {_p}%)" to player
		send "&7Server total: &a%server resource count% files (%server resource size% MB)" to player`
    },
    since: "1.3.9", related: ["event-resource-download-reload", "cond-resource-state"]
  },
  {
    id: "cond-resource-state", category: "conditions",
    name: {
      ru: "Условия состояния загрузки/перезагрузки ресурсов игрока",
      en: "Player Resource Download & Reload State Conditions"
    },
    syntax: [
      "<player> is [not] downloading [resources | assets]",
      "<player> is [not] reloading [resources | resource pack | packs | assets]",
      "<player> has [not] loaded resources   |   <player> is [not] resource ready"
    ],
    desc: {
      ru: "Позволяют в любой момент проверить, скачивает ли игрок сейчас серверные ресурсы, перезагружает ли ресурспаки Minecraft или уже полностью загрузил все ассеты (например, чтобы временно не запускать вступительную катсцену, запретить движение/урон во время загрузки или показать свой HUD-индикатор).",
      en: "Checks at any time whether a player is currently downloading server resources, reloading Minecraft resource packs, or has fully loaded all assets (e.g. to pause intro cutscenes, protect players from damage while loading, or show a custom HUD status indicator)."
    },
    example: {
      ru: `# Защита от урона, пока у игрока качаются или применяются ресурсы сервера
on player damage:
	if victim is downloading resources or reloading resources:
		cancel event

# Открывать вступительное меню только после полной загрузки ресурсов
command /intro:
	trigger:
		if player has not loaded resources:
			send "&eДождитесь окончания загрузки ресурсов (%download percent%%)!" to player
			stop
		send "&aЗапускаем вступление!" to player`,
      en: `# Protect players from damage while downloading or reloading server resources
on player damage:
	if victim is downloading resources or reloading resources:
		cancel event

# Only start an intro sequence once resources are fully ready
command /intro:
	trigger:
		if player has not loaded resources:
			send "&ePlease wait for resources to finish loading (%download percent%%)!" to player
			stop
		send "&aStarting intro!" to player`
    },
    since: "1.3.9", related: ["event-resource-download-reload", "expr-resource-download-reload"]
  },
  {
    id: "vanilla-ui-hud-v140", category: "hud",
    name: {
      ru: "Замена экрана смерти, F3, Vitals, Loading Overlay и 22 цели в Studio",
      en: "Death Screen, F3, Vitals, Loading Overlay & 22 Studio Replacement Targets"
    },
    syntax: [
      "on open death:  |  on open stats:  |  on open social:  |  on open sleep:",
      "open vanilla <respawn|language|resource_packs|skin_customization|chat_settings|stats|social|lan> [for <target>]",
      "hide vanilla <vitals|debug|resource_overlay|portal|vignette|sleep_fade|spyglass|helmet|frostbite> [for <target>]",
      "box fullscreen color #FF050811 gradient #FF0C1628 layer 100 design nanovg"
    ],
    desc: {
      ru: "Расширение глобальной системы замены ванильного UI в **v1.4.0** для **GUI-меню и HUD-оверлеев** + встроенный пример `-loading_screens.sc`:\n• **Новые перехватываемые экраны:** `death` (кастомный экран смерти с кнопкой `run \"vanilla:respawn\"` или эффектом `open vanilla respawn for player`), `stats`, `social`, `sleep`, `controls`, `video`, `sound`, `language`, `resource_packs`, `skin_customization`, `chat_settings`, `command_block`, `lectern`, `dispenser`, `dropper`, `ender_chest`, `blast_furnace`, `smoker`, `creative_inventory`.\n• **Новые скрываемые HUD-оверлеи:** `vitals` (HP + Еда + Броня + Воздух + Опыт разом), `debug` (F3), `resource_overlay` (встроенная карточка прогресса загрузки ScriptCraft), `portal`, `vignette`, `sleep_fade`, `spyglass`, `helmet`, `frostbite`.\n• **Studio GUI/HUD Editor:** 2-колоночный выбор замены (**14 ванильных меню** + **8 ванильных HUD**) с генерацией готовых шаблонов `[+]` и поддержкой `box fullscreen` прямо на холсте.\n• **По умолчанию в моде:** добавлен выключенный скрипт `scripts/-loading_screens.sc` (`/sc enable loading_screens`) — готовые полноэкранные экраны загрузки и перезагрузки ресурсов поверх красного экрана Mojang (`layer 100..104`).",
      en: "Expanded global vanilla UI replacement in **v1.4.0** covering both **GUI menus and HUD overlays**, plus the bundled `-loading_screens.sc` example:\n• **New interceptable screens:** `death` (custom death screen with `run \"vanilla:respawn\"` or `open vanilla respawn for player`), `stats`, `social`, `sleep`, `controls`, `video`, `sound`, `language`, `resource_packs`, `skin_customization`, `chat_settings`, `command_block`, `lectern`, `dispenser`, `dropper`, `ender_chest`, `blast_furnace`, `smoker`, `creative_inventory`.\n• **New hideable HUD overlays:** `vitals` (HP + Food + Armor + Air + XP shorthand), `debug` (F3), `resource_overlay` (ScriptCraft's built-in resource download card), `portal`, `vignette`, `sleep_fade`, `spyglass`, `helmet`, `frostbite`.\n• **Studio GUI/HUD Editor:** 2-column Vanilla UI & HUD Replacement picker (**14 GUI menus** + **8 HUD overlays**) with 1-click `[+]` preset templates and native `box fullscreen` support.\n• **Bundled example:** disabled-by-default `scripts/-loading_screens.sc` (`/sc enable loading_screens`) providing custom resource download and Minecraft reload screens drawn above Mojang's LoadingOverlay (`layer 100..104`)."
    },
    example: {
      ru: `# 1. Кастомный экран смерти с мгновенным возрождением
on open death:
	cancel event
	open screen "Вы погибли" to player:
		box fullscreen color #BB1A050A layer 0 design nanovg
		box at 0 0 size 240x132 anchor center color #EB11090E border #EF4444 radius 10 shadow layer 1 design nanovg
		text "&#F87171&lВЫ ПОГИБЛИ" at 0 -36 anchor center shadow scale 1.4 layer 2
		button "Возродиться" at 0 4 size 164x22 anchor center bg #DC2626 radius 5 run "vanilla:respawn" layer 2
		button "Выйти в меню" at 0 32 size 164x22 anchor center run "vanilla:disconnect" layer 2

# 2. Свой минималистичный HUD вместо F3 и стандартных полосок
on join:
	hide vanilla vitals for player
	hide vanilla debug for player
	hide vanilla resource_overlay for player`,
      en: `# 1. Custom Death Screen with instant respawn button
on open death:
	cancel event
	open screen "You Died" to player:
		box fullscreen color #BB1A050A layer 0 design nanovg
		box at 0 0 size 240x132 anchor center color #EB11090E border #EF4444 radius 10 shadow layer 1 design nanovg
		text "&#F87171&lYOU DIED" at 0 -36 anchor center shadow scale 1.4 layer 2
		button "Respawn" at 0 4 size 164x22 anchor center bg #DC2626 radius 5 run "vanilla:respawn" layer 2
		button "Title Screen" at 0 32 size 164x22 anchor center run "vanilla:disconnect" layer 2

# 2. Minimal custom HUD replacing vitals, F3 debug, and default download card
on join:
	hide vanilla vitals for player
	hide vanilla debug for player
	hide vanilla resource_overlay for player`
    },
    since: "1.4.0", related: ["vanilla-ui-replace", "hud-vanilla", "event-open", "event-resource-download-reload"]
  },
  {
    id: "cond-waypoint-radius", category: "conditions",
    name: {
      ru: "Проверка вейпоинтов рядом и их наличия (in radius)",
      en: "Waypoint Existence & Radius Checks (in radius)"
    },
    syntax: [
      "if waypoint \"<id>\" [for <player>] is [not] in radius <R> of <player | entity | location>:",
      "if waypoint \"<id>\" [for <player>] exists | does not exist | is [not] set:",
      "if <player> has [no] waypoint [\"<id>\"] [in radius <R> [of <center>]]:",
      "if there is [no] waypoint [\"<id>\"] [in radius <R> of <center>] [for <player>]:"
    ],
    desc: {
      ru: "Условия проверки наличия 3D-вейпоинтов у игрока и попадания конкретной (или любой) метки в заданный 3D-радиус с учётом измерения (**v1.4.1**):\n• `waypoint \"<id>\" is in radius <R> of <центр>` (алиас `is within <R> [blocks] of <центр>`) — проверяет, существует ли вейпоинт `<id>` у игрока и находится ли он не дальше `<R>` блоков от центра (игрок, сущность, локация или блок).\n• `player has waypoint \"<id>\" in radius <R>` — компактная форма проверки конкретного или любого (`player has waypoint in radius 5`) вейпоинта рядом с игроком.\n• `there is waypoint [\"<id>\"] in radius <R> of <центр>` / `there is no waypoint ...` — естественная проверка присутствия меток в зоне.\n• Поддерживаются отрицания (`is not in radius`, `does not exist`, `has no waypoint`, `there is no waypoint`).",
      en: "Conditions to check whether a player has a specific (or any) 3D waypoint active and whether it lies within a 3D radius in the same dimension (**v1.4.1**):\n• `waypoint \"<id>\" is in radius <R> of <center>` (alias `is within <R> [blocks] of <center>`) — checks whether waypoint `<id>` exists for the player and is within `<R>` blocks of a player, entity, or location.\n• `player has waypoint \"<id>\" in radius <R>` — concise check for a named or any (`player has waypoint in radius 5`) waypoint near the player.\n• `there is waypoint [\"<id>\"] in radius <R> of <center>` / `there is no waypoint ...` — natural presence check in an area.\n• Full negation support (`is not in radius`, `does not exist`, `has no waypoint`, `there is no waypoint`)."
    },
    example: {
      ru: `# Проверка конкретного вейпоинта в радиусе 5 блоков от игрока
on player move:
	if waypoint "button" is in radius 5 of player:
		send "&aВы рядом с меткой button!" to player
	else if player has waypoint "button":
		remove waypoint "button" for player

# Проверка наличия любой метки рядом с игроком
command /nearwp:
	if there is waypoint in radius 5 of player:
		send "&eБлижайшая метка: %nearest waypoint in radius 5 of player%" to player
	else:
		send "&7В радиусе 5 блоков меток нет." to player`,
      en: `# Check whether a specific waypoint is within 5 blocks of the player
on player move:
	if waypoint "button" is in radius 5 of player:
		send "&aYou are near the button waypoint!" to player
	else if player has waypoint "button":
		remove waypoint "button" for player

# Check if any waypoint exists near the player
command /nearwp:
	if there is waypoint in radius 5 of player:
		send "&eNearest waypoint: %nearest waypoint in radius 5 of player%" to player
	else:
		send "&7No waypoints within 5 blocks." to player`
    },
    since: "1.4.1", related: ["hud-waypoints", "expr-waypoint-query"]
  },
  {
    id: "expr-waypoint-query", category: "expressions",
    name: {
      ru: "Выражения и цикл по вейпоинтам (loop waypoints, nearest, distance, location)",
      en: "Waypoint Queries & Loop (loop waypoints, nearest, distance, location)"
    },
    syntax: [
      "location of waypoint \"<id>\" [of|for <player>]",
      "distance to waypoint \"<id>\" [of|for <player>]",
      "nearest waypoint [of|for <player>] [in radius <R> [of <center>]]",
      "[all] waypoints [of|for <player>] [in radius <R> of <center>]",
      "loop [all] waypoints [of|for <player>] [in radius <R> of <center>]:"
    ],
    desc: {
      ru: "Полный набор выражений и цикл `loop waypoints` для работы с активными 3D-метками игрока (**v1.4.1**):\n• `location of waypoint \"<id>\"` — возвращает `ScriptLocation` метки (можно телепортировать, считать дистанцию и смещения `~~vector(...)`).\n• `distance to waypoint \"<id>\"` — точная 3D-дистанция от игрока до метки.\n• `nearest waypoint [in radius <R> [of <центр>]]` — ID ближайшей метки (или `<none>`, если рядом ничего нет).\n• `[all] waypoints [in radius <R> of <центр>]` — список ID всех меток игрока (совместим с `contains`, `size of` и `send`).\n• `loop waypoints [in radius <R> of <центр>]:` — перебор всех меток от ближайшей к дальней с плейсхолдерами `%loop-waypoint%`, `%loop-value%`, `%loop-distance%`, `%loop-text%`, `%loop-x%`, `%loop-y%`, `%loop-z%`, `%loop-location%`, `%loop-index%` (поддерживает `wait` внутри цикла).",
      en: "Full set of expressions and `loop waypoints` for querying active 3D player waypoints (**v1.4.1**):\n• `location of waypoint \"<id>\"` — returns the waypoint's `ScriptLocation` (usable with teleport, distance, and `~~vector(...)`).\n• `distance to waypoint \"<id>\"` — exact 3D distance from the player to the waypoint.\n• `nearest waypoint [in radius <R> [of <center>]]` — ID of the closest waypoint (or `<none>` if none match).\n• `[all] waypoints [in radius <R> of <center>]` — list of matching waypoint IDs (works with `contains`, `size of`, and `send`).\n• `loop waypoints [in radius <R> of <center>]:` — iterates waypoints sorted nearest-first, setting `%loop-waypoint%`, `%loop-value%`, `%loop-distance%`, `%loop-text%`, `%loop-x%`, `%loop-y%`, `%loop-z%`, `%loop-location%`, `%loop-index%` (supports `wait` inside the loop)."
    },
    example: {
      ru: `# Перебрать все вейпоинты игрока в радиусе 10 блоков
command /scanwp:
	loop waypoints in radius 10 of player:
		send "&e#%loop-index% &f%loop-waypoint% &7(%loop-distance% м) — %loop-text%" to player

# Проверка списка вейпоинтов и телепорт к ближайшему
command /tpnear:
	set {near} to nearest waypoint in radius 30 of player
	if {near} is set:
		teleport player to location of waypoint {near} of player`,
      en: `# Iterate all player waypoints within 10 blocks
command /scanwp:
	loop waypoints in radius 10 of player:
		send "&e#%loop-index% &f%loop-waypoint% &7(%loop-distance% m) — %loop-text%" to player

# Query nearest waypoint and teleport to its location
command /tpnear:
	set {near} to nearest waypoint in radius 30 of player
	if {near} is set:
		teleport player to location of waypoint {near} of player`
    },
    since: "1.4.1", related: ["hud-waypoints", "cond-waypoint-radius"]
  },
  {
    id: "studio-universal-editor", category: "commands",
    name: {
      ru: "Универсальный Редактор Studio (15 фич), Схематики, 3D-превью, FX Studio, Prop Gizmo и скроллбары (v1.5.2)",
      en: "Universal Studio Editor (15 Features), Schematics, 3D Previews, FX Studio, Prop Gizmo & Scrollbars (v1.5.2)"
    },
    syntax: [
      "❖ Editor  →  GUI | HUD | 3D | Waypoint | NPC | Region | Schematic | Attribute | Mob/Entity | Block | Item | Recipe | Loot | FX | Prop",
      "Feature Browser:  Collapsible Categories + Global Search + ★ Pinned Favorite Items"
    ],
    desc: {
      ru: "Кнопка визуального конструктора в Studio называется **«❖ Редактор»** (`❖ Editor`) и объединяет **все 14 типов фич скрипта** с реальными интерактивными превью (**улучшено в v1.4.8**):\n• **Атрибуты** — выбор целей и просмотр восстановления.\n• **Перетаскиваемые мышкой скроллбары по всей Studio (v1.4.6):** все списки, панели свойств, инспекторы, Журнал, История, Закладки, Менеджер переменных, Аниматор, GUI/HUD и Универсальный Редактор поддерживают захват и плавное перетаскивание ползунка ЛКМ, а также мгновенный клик по треку.\n• **FX Studio & 3D Prop Gizmo (`attach prop`, v1.4.6):**\n  – **Частицы (`define particle` / FX Studio):** Tab-автодополнение `sprite`/`bone`, реальная подгрузка PNG-спрайтов (из кэша, `resources/` и ваниллы), миниатюра спрайта в тулбаре, 3D-сетка пола, градиент `color_start → color_end` и кнопка `💥 Залп`.\n  – **3D-пропы (`attach prop` / Prop Gizmo):** редактирует `attach prop` напрямую! Реальный `PlayerPropLayer` (предметы и `.geo.json` прямо на костях игрока 1-в-1), точные 3D-стрелки `Move` / 3D-кольца `Rotate` / кубики `Scale`, переключатели **`Все`** (все пропы скрипта одновременно) и **`Шаг`** (анимация ходьбы), Tab-автодополнение (`model`, `item`, `texture`, `animation`, `bones`, `map`) и интерактивная полоска костей (кадрирование `bones` и `Auto-Rig` для `rigged`-брони!).\n• **3D-экраны, Регионы, Транспорт, Крафты, Лут, NPC, Блоки, Предметы и Метки:** настройка кликабельности и `click_sound` для 3D-экранов, **🎥 3D-камера** для регионов, пины мест `D`/`P`/`G`, `hitbox: auto`, тест освещения, орбита ЛКМ / панорама ПКМ+СКМ, тумблер **«Жёлтый линтер»** в Настройках Studio и обновлённое **контекстное Tab-автодополнение кода** в редакторе Studio (свойства `define region`/`define particle`/`define loot`, хвостовые опции `attach prop`, `create world screen`, `play block animation`, `spawn vfx` и выражения транспорта).",
      en: "The visual builder button in Studio is **“❖ Editor”** and unifies **all 14 script feature types** with live interactive previews (**upgraded in v1.4.8**):\n• **Attributes** — select targets and preview recovery.\n• **Mouse-Draggable Scrollbars Everywhere in Studio (v1.4.6):** every panel, inspector, modal, Journal, History, Bookmarks, Variables Manager, Animator, GUI/HUD, and Universal Editor supports smooth LMB thumb dragging and click-to-jump on the scrollbar track.\n• **FX Studio & Upgraded 3D Prop Gizmo (`attach prop`, v1.4.6):**\n  – **Particles (`define particle` / FX Studio):** Tab resource autocomplete for `sprite`/`bone`, real PNG sprite loading (from cache, local `resources/`, and vanilla packs), toolbar sprite thumbnail, floor grid, `color_start → color_end` gradient bar, and `💥 Burst`.\n  – **3D Props (`attach prop` / Prop Gizmo):** edits `attach prop` lines directly! Renders live through `PlayerPropLayer` (exact in-game items & `.geo.json` models), exact 3D `Move` arrows / `Rotate` rings / `Scale` cubes, **`All`** multi-prop preview, **`Walk`** animation toggle, Tab autocomplete (`model`, `item`, `texture`, `animation`, `bones`, `map`), and an interactive Bone Slicer / `Auto-Rig` bar for single-model `rigged` armor!\n• **3D Screens, Regions, Vehicles, Recipes, Loot, NPCs, Blocks, Items & Waypoints:** 3D Screen click filter & `click_sound` fields, Region **🎥 3D Free-Cam**, vehicle `D`/`P`/`G` seat pins, `hitbox: auto`, Lighting test, LMB orbit / RMB+MMB pan, a **“Yellow linter”** toggle in Studio Settings, and updated **context-aware Studio Tab autocomplete** (`define region`/`define particle`/`define loot` properties, inline `attach prop` / `create world screen` / `play block animation` / `spawn vfx` options, and vehicle expressions)."
    },
    example: {
      ru: `# Откройте любой .sc скрипт в Studio (F3 + \`) и нажмите «❖ Редактор»
# Доступны 14 редакторов: GUI, HUD, 3D, Waypoints, NPC, Регионы, Атрибуты, Мобы/Транспорт, Блоки, Предметы, Крафты, Лут, FX и 3D-Пропы (attach prop).
define region safe_hub:
	name: "&bГлавный Хаб"
	world: "minecraft:overworld"
	shape: cuboid
	pos1: -30 55 -30
	pos2: 30 110 30
	color: "#38BDF8"
	pvp: false
	break: false
	place: false`,
      en: `# Open any .sc script in Studio (F3 + \`) and click "❖ Editor"
# All 14 visual editors ready: GUI, HUD, 3D Screens, Waypoints, NPCs, Regions, Attributes, Mobs/Vehicles, Blocks, Items, Recipes, Loot, FX & 3D Props (attach prop).
define region safe_hub:
	name: "&bMain Hub"
	world: "minecraft:overworld"
	shape: cuboid
	pos1: -30 55 -30
	pos2: 30 110 30
	color: "#38BDF8"
	pvp: false
	break: false
	place: false`
    },
    since: "1.4.3", related: ["studio-schematics-editor", "studio-live-linter", "struct-define-particle", "eff-prop-attach", "struct-define-region", "struct-define-loot", "studio-variables-manager"]
  },
  {
    id: "struct-define-region", category: "structures",
    name: {
      ru: "Система зон и регионов с 3D-границами и свободной 3D-камерой (define region)",
      en: "WorldGuard-Style Regions & Zones with 3D Boundaries and Free-Cam Picker (define region)"
    },
    syntax: [
      "define region <id | __global__>:\n\tname: \"<title>\"\n\tworld: \"minecraft:overworld\" | \"any\"\n\tshape: cuboid | sphere | cylinder | global\n\tpos1: <x y z>          # for cuboid\n\tpos2: <x y z>          # for cuboid\n\tcenter: <x y z>        # for sphere / cylinder\n\tradius: <N>            # for sphere / cylinder\n\tmin_y: <Y> / max_y: <Y> # for cylinder\n\tpriority: <int>\n\tcolor: \"#38BDF8\"\n\tpvp | break | place | build | interact | damage | invincible | fall_damage | hunger | mob_spawn | explosions | item_drop | item_pickup | entry: true | false\n\tbypass_permission: \"<node>\"\n\tgreeting: \"<msg>\"\n\tfarewell: \"<msg>\"\n\tmusic: \"<sound_id>\"\n\t# Atmosphere & Post-FX (v1.4.4–1.4.5):\n\tfog_color: \"#HEX\"  |  fog_start: <N>  |  fog_end: <N>  |  sky_color: \"#HEX\"\n\tambient_light: <0..1>  |  light_tint: \"#HEX\"  |  time: <-1|0..24000>\n\tweather: inherit|clear|rain|storm|snow|ash  |  transition_time: <sec>\n\tvignette: <0..1>  |  vignette_color: \"#HEX\"  |  blur: <0..1>  |  grain: <0..1>  |  glitch: <0..1>  |  color_tint: \"#HEX\"  |  tint_alpha: <0..1>",
      "on enter region [\"<id>\"]:  /  on leave region [\"<id>\"]:   # event-region, %region%, %region_name%",
      "if <player|loc> is [not] in region \"<id>\"   /   if <player|loc> is [not] in any region",
      "if region \"<id>\" allows|denies \"<flag>\"",
      "set flag \"<flag>\" of region \"<id>\" to true|false",
      "show region boundaries [of \"<id>\"] [for <target>]   /   hide region boundaries [for <target>]",
      "event-region  |  region of <player>  |  regions of <player>  |  region at <loc>  |  all regions  |  players in region \"<id>\""
    ],
    desc: {
      ru: "Полноценная встроенная система регионов и защищённых зон (**аналог WorldGuard для Forge 1.20.1**, добавлена в **v1.4.3**, расширена в **v1.4.4–1.4.5**) с O(1) пространственной сеткой чанков, мировым регионом **`__global__`**, каскадным наследованием флагов, 12 флагами защиты, плавной атмосферой / Пост-FX и **свободной 3D-камерой выделения прямо из Studio**:\n• **Четыре формы и наследование:** `cuboid`, `sphere`, `cylinder`, а также мировой **`__global__`** (`shape: global`, приоритет `-1000`). Если флаг в дочернем регионе не задан, он наследуется от нижележащих регионов или `__global__`.\n• **12 флагов защиты + алиасы:** `pvp`, `break`, `place` (`build`), `interact`, `damage` (`invincible: true` = `damage: false`), `fall_damage`, `hunger`, `mob_spawn`, `explosions`, `item_drop`, `item_pickup`, `entry`.\n• **Атмосфера и Пост-FX (v1.4.4–1.4.5):** плавные переходы тумана (`fog_color`, `fog_start`, `fog_end`), неба (`sky_color`), освещения (`ambient_light`, `light_tint`), визуального времени суток (`time`), погоды (`clear`/`rain`+молнии `storm`/`snow`/`ash`), виньетки, размытия, зерна, RGB-глитча и тонировки (см. **`region-atmosphere-global`**).\n• **Свободная 3D-камера в Studio (без палок и команд!):** в **❖ Редакторе** нажмите **«🎥 Выделить в мире (3D-камера)»**: `WASD + Space/Shift` — полёт, **ЛКМ** / **ПКМ** — границы, **Q** — форма, **Enter / F** — сохранить, **Esc** — отмена.",
      en: "Built-in WorldGuard-style region & zone protection system for Forge 1.20.1 (**added in v1.4.3**, expanded in **v1.4.4–1.4.5**) with an O(1) spatial chunk grid, world-wide **`__global__`** support, cascading flag inheritance, 12 protection flags, smooth atmosphere/Post-FX transitions, and a **detached 3D Free-Cam picker in Studio**:\n• **Four Shapes & Cascading Inheritance:** `cuboid`, `sphere`, `cylinder`, plus world-wide **`__global__`** (`shape: global`, default priority `-1000`). Any flag left unset on a child region inherits its allow/deny value from lower-priority regions or `__global__`.\n• **12 Protection Flags + Aliases:** `pvp`, `break`, `place` (`build`), `interact`, `damage` (`invincible: true` = `damage: false`), `fall_damage`, `hunger`, `mob_spawn`, `explosions`, `item_drop`, `item_pickup`, and `entry`.\n• **Atmosphere & Post-FX (v1.4.4–1.4.5):** smooth fog (`fog_color`, `fog_start`, `fog_end`), `sky_color`, lighting (`ambient_light`, `light_tint`), visual `time`, `weather` (`clear`/`rain`/`storm`/`snow`/`ash`), vignette, Gaussian blur, film grain, RGB glitch, and color tint — see **`region-atmosphere-global`**.\n• **Studio 3D Free-Cam Picker:** open any region in **❖ Editor** and click **“🎥 Pick in World (3D Cam)”**: `WASD + Space/Shift` to fly, **LMB** / **RMB** for corners, **Q** cycles shape, **Enter / F** saves straight back to Studio, **Esc** cancels."
    },
    example: {
      ru: `# === РАСШИРЕННЫЙ ПРИМЕР СИСТЕМЫ РЕГИОНОВ (v1.4.3) ===
# 1. Главная безопасная зона Спавна (кубоид, приоритет 10)
define region spawn_hub:
	name: "&bБезопасный Спавн"
	world: "minecraft:overworld"
	shape: cuboid
	pos1: -40 50 -40
	pos2: 40 120 40
	priority: 10
	color: "#38BDF8"
	pvp: false
	build: false
	damage: false
	fall_damage: false
	hunger: false
	mob_spawn: false
	explosions: false
	bypass_permission: "region.spawn.admin"
	greeting: "&aВы вошли в &bБезопасный Спавн &7(PvP и урон отключены)"
	farewell: "&7Вы покинули безопасную зону Спавна"

# 2. PvP-арена ВНУТРИ спавна (цилиндр, приоритет 25 — перекрывает флаги spawn_hub!)
define region pvp_arena:
	name: "&cКолизей PvP"
	world: "minecraft:overworld"
	shape: cylinder
	center: 0 64 25
	radius: 14
	min_y: 60
	max_y: 88
	priority: 25
	color: "#EF4444"
	pvp: true
	damage: true
	break: false
	place: false
	item_drop: false
	greeting: "&c⚔ Вы на Арене Колизея! PvP включено!"
	farewell: "&aВы вышли с Арены"

# 3. Закрытый секретный бункер (сфера, вход запрещён без права sector.vip)
define region vip_vault:
	name: "&6Секретное Хранилище"
	world: "minecraft:overworld"
	shape: sphere
	center: 18 66 -18
	radius: 8
	priority: 30
	color: "#F59E0B"
	entry: false
	break: false
	place: false
	bypass_permission: "sector.vip"
	greeting: "&6Добро пожаловать в VIP-хранилище!"

# 4. События входа и выхода из регионов (работают с %region%, %region_name% и event-region)
on enter region "spawn_hub":
	give player effect regeneration for 3 seconds level 1
	send actionbar "&b✦ Вы в зоне %region_name% &7(%region%)" to player

on enter region "pvp_arena":
	set {arena_players::%player%} to true
	play sound "minecraft:entity.ender_dragon.growl" to player with volume 0.5 pitch 1.3
	send title "&c⚔ КОЛИЗЕЙ" with subtitle "&7Осторожно: PvP активно!" to player

on leave region "pvp_arena":
	delete {arena_players::%player%}

# 5. Информация о текущей зоне, игроках внутри и списке всех регионов
command /zone:
	set {_reg} to region of player
	if player is in any region:
		send "&bВы в регионе: &e%{_reg}% &7(все зоны: %regions of player%)" to player
		if region {_reg} allows "pvp":
			send "&cPvP в этой зоне РАЗРЕШЕНО!" to player
		else:
			send "&aPvP в этой зоне защищено." to player
		send "&7Игроки в этой зоне: &f%players in region {_reg}%" to player
	else:
		send "&7Вы в дикой местности. Всего регионов: &f%all regions%" to player

# 6. Динамическое переключение флага PvP на Арене в рантайме (без перезагрузки!)
command /togglearena:
	permission: 2
	if region "pvp_arena" allows "pvp":
		set flag "pvp" of region "pvp_arena" to false
		broadcast "&a[Арена] Перемирие! PvP на арене временно отключено."
	else:
		set flag "pvp" of region "pvp_arena" to true
		broadcast "&c[Арена] Бой открыт! PvP на арене включено!"

# 7. Подсветка 3D-границ всех регионов или одного конкретного региона
command /borders [text]:
	permission: 2
	if arg-1 is "off":
		hide region boundaries for player
		send "&73D-границы регионов скрыты." to player
	else if arg-1 is set:
		show region boundaries of arg-1 for player
		send "&bПодсвечены 3D-границы региона &e%arg-1%&b." to player
	else:
		show region boundaries for player
		send "&bПоказаны 3D-границы всех регионов. &7(/borders off — скрыть)" to player`,
      en: `# === EXTENDED REGION SYSTEM EXAMPLE (v1.4.3) ===
# 1. Main Safe Spawn Hub (cuboid, priority 10)
define region spawn_hub:
	name: "&bSafe Spawn Hub"
	world: "minecraft:overworld"
	shape: cuboid
	pos1: -40 50 -40
	pos2: 40 120 40
	priority: 10
	color: "#38BDF8"
	pvp: false
	build: false
	damage: false
	fall_damage: false
	hunger: false
	mob_spawn: false
	explosions: false
	bypass_permission: "region.spawn.admin"
	greeting: "&aEntered &bSafe Spawn Hub &7(PvP & damage disabled)"
	farewell: "&7You left the Safe Spawn Hub"

# 2. PvP Arena INSIDE Spawn (cylinder, priority 25 — overrides spawn_hub flags!)
define region pvp_arena:
	name: "&cPvP Colosseum"
	world: "minecraft:overworld"
	shape: cylinder
	center: 0 64 25
	radius: 14
	min_y: 60
	max_y: 88
	priority: 25
	color: "#EF4444"
	pvp: true
	damage: true
	break: false
	place: false
	item_drop: false
	greeting: "&c⚔ Entered the Colosseum! PvP is ENABLED!"
	farewell: "&aYou left the Arena"

# 3. Restricted VIP Vault (sphere, entry blocked unless player has sector.vip)
define region vip_vault:
	name: "&6Secret VIP Vault"
	world: "minecraft:overworld"
	shape: sphere
	center: 18 66 -18
	radius: 8
	priority: 30
	color: "#F59E0B"
	entry: false
	break: false
	place: false
	bypass_permission: "sector.vip"
	greeting: "&6Welcome to the VIP Vault!"

# 4. Region enter / leave events (%region%, %region_name%, and event-region)
on enter region "spawn_hub":
	give player effect regeneration for 3 seconds level 1
	send actionbar "&b✦ Inside %region_name% &7(%region%)" to player

on enter region "pvp_arena":
	set {arena_players::%player%} to true
	play sound "minecraft:entity.ender_dragon.growl" to player with volume 0.5 pitch 1.3
	send title "&c⚔ COLOSSEUM" with subtitle "&7Watch out: PvP is active!" to player

on leave region "pvp_arena":
	delete {arena_players::%player%}

# 5. Inspect current zone, flags, players inside, and all regions
command /zone:
	set {_reg} to region of player
	if player is in any region:
		send "&bCurrent region: &e%{_reg}% &7(overlapping: %regions of player%)" to player
		if region {_reg} allows "pvp":
			send "&cPvP is ALLOWED in this zone!" to player
		else:
			send "&aThis zone is PvP-protected." to player
		send "&7Players inside: &f%players in region {_reg}%" to player
	else:
		send "&7Wilderness. Defined regions: &f%all regions%" to player

# 6. Toggle PvP flag dynamically at runtime (no reload needed!)
command /togglearena:
	permission: 2
	if region "pvp_arena" allows "pvp":
		set flag "pvp" of region "pvp_arena" to false
		broadcast "&a[Arena] Ceasefire! Arena PvP is now disabled."
	else:
		set flag "pvp" of region "pvp_arena" to true
		broadcast "&c[Arena] Fight! Arena PvP is now enabled!"

# 7. Show/hide live 3D boundaries of all regions or a specific one
command /borders [text]:
	permission: 2
	if arg-1 is "off":
		hide region boundaries for player
		send "&73D region boundaries hidden." to player
	else if arg-1 is set:
		show region boundaries of arg-1 for player
		send "&bShowing 3D boundaries for &e%arg-1%&b." to player
	else:
		show region boundaries for player
		send "&bShowing 3D boundaries for all regions. &7(/borders off to hide)" to player`
    },
    since: "1.4.3", related: ["studio-universal-editor", "eff-fill-schematics", "hud-waypoints"]
  },
  {
    id: "struct-define-loot", category: "structures",
    name: {
      ru: "Лут-таблицы с весами, шансами и визуальным редактором (define loot)",
      en: "Weighted Loot Tables, Chest Filling & Visual Editor (define loot)"
    },
    syntax: [
      "define loot <id>:\n\trolls: <N> | <min..max>\n\tbonus_rolls: <N>\n\tentry: <item_id> [count <N|min..max>] [weight <W>] [chance <0..1|N%>] [name \"...\"] [lore \"l1 | l2\"]",
      "give loot \"<id>\" to <target> [rolls <N>]",
      "drop loot \"<id>\" at <location|target> [rolls <N>]",
      "fill chest at <location|targeted block> with loot \"<id>\" [rolls <N>] [clear]"
    ],
    desc: {
      ru: "Объявляет переиспользуемые таблицы лута (**v1.4.3**) для боссов, сундуков снабжения, кейсов и квестов — с взвешенным выбором (`weight`), дополнительным процентом выпадения (`chance`), диапазоном количества (`count 2..5`), кастомными именами/лором и полной поддержкой кастомных `define item` / `define block`!\n• **Визуальный редактор в Studio (`❖ Редактор` → `LOOT`):** показывает карточки каждого дропа с реальными иконками предметов, кнопками `+ Дроп` / `Дубл.` / `✕` и живым расчётом итогового **% шанса** с полосой вероятности.\n• **Три готовых эффекта выдачи:** выдать в инвентарь (`give loot`), выбросить в мире (`drop loot`) или случайно раскидать по слотам сундука/бочки/шалкера (`fill chest ... with loot ... [clear]`).",
      en: "Defines reusable weighted loot tables (**v1.4.3**) for bosses, supply crates, cases, and quests — supporting weighted selection (`weight`), independent drop chance (`chance`), stack count ranges (`count 2..5`), custom hover names & lore, and full custom `define item` / `define block` support!\n• **Visual Loot Editor in Studio (`❖ Editor` → `LOOT`):** displays every drop card with real item icons, `+ Drop` / `Dup` / `✕` controls, and live calculated effective **% drop probability** bars.\n• **Three Delivery Effects:** grant directly to inventory (`give loot`), spawn physical item drops (`drop loot`), or scatter items into random slots of any chest/barrel/container (`fill chest ... with loot ... [clear]`)."
    },
    example: {
      ru: `define loot supply_crate:
	rolls: 2..4
	bonus_rolls: 1
	entry: minecraft:iron_ingot count 3..8 weight 50
	entry: minecraft:golden_apple count 1..2 weight 20 chance 75%
	entry: minecraft:diamond count 1..3 weight 10 chance 0.4 name "&bАлмаз снабжения" lore "&7Редкая находка"

command /crate:
	give loot "supply_crate" to player
	send "&aВы открыли ящик снабжения!" to player

command /fillbox:
	fill chest at targeted block with loot "supply_crate" clear
	send "&eСундук в прицеле заполнен случайным лутом!" to player`,
      en: `define loot supply_crate:
	rolls: 2..4
	bonus_rolls: 1
	entry: minecraft:iron_ingot count 3..8 weight 50
	entry: minecraft:golden_apple count 1..2 weight 20 chance 75%
	entry: minecraft:diamond count 1..3 weight 10 chance 0.4 name "&bSupply Diamond" lore "&7Rare drop"

command /crate:
	give loot "supply_crate" to player
	send "&aYou opened a supply crate!" to player

command /fillbox:
	fill chest at targeted block with loot "supply_crate" clear
	send "&eTarget chest filled with random loot!" to player`
    },
    since: "1.4.3", related: ["studio-universal-editor", "struct-define-recipe", "struct-define-region"]
  },
  {
    id: "studio-variables-manager", category: "commands",
    name: {
      ru: "Живой визуальный менеджер переменных Studio (variables.json)",
      en: "Live Visual Variables Manager in Studio (variables.json)"
    },
    syntax: [
      "Studio Explorer  →  variables/variables.json   (◈ Tree / { } JSON toggle)",
      "Live RAM Sync:  {persistent} + {-temporary} + {namespace::sub::key} Tree + Backups Restore"
    ],
    desc: {
      ru: "Открытие `variables/variables.json` в проводнике Studio теперь автоматически запускает **Живой визуальный менеджер переменных** (**v1.4.3**) вместо сырого JSON-текста (переключиться обратно в текстовый `{ } JSON` можно в 1 клик, причём ручное сохранение JSON тоже мгновенно перечитывается в RAM сервера и больше не перезатирается автосохранением!):\n• **Иерархическое дерево `::`:** переменные вида `{roles::Steve::rank}` и `{coins::Alex}` автоматически группируются в сворачиваемые папки (`roles → Steve → rank`) с подсчётом ключей и подсветкой типов (`строка`, `число`, `boolean`).\n• **Прямая синхронизация с RAM сервера:** показывает одновременно **постоянные `{var}`** и **временные `{-var}`** переменные в реальном времени; режим **Live Watch** обновляет значения каждые 2 секунды без нажатия кнопок.\n• **Мгновенное редактирование и массовые действия:** правый инспектор позволяет создать переменную, сменить её тип (`string`/`number`/`boolean`) или переименовать ключ, удалить одну переменную или **целую ветку `prefix::*`** (с подтверждением) — изменения сразу применяются на сервере и мгновенно обновляют HUD и 3D-экраны!\n• **Менеджер бэкапов:** встроенная кнопка **«Бэкапы»** показывает все `variables-*.json`, позволяет снять ручной снимок и откатить базу переменных в 2 клика без перезапуска сервера.",
      en: "Opening `variables/variables.json` in Studio Explorer now automatically launches the **Live Visual Variables Manager** (**v1.4.3**) instead of raw JSON (a 1-click **◈ Tree / { } JSON** toggle lets you switch anytime, and saving raw JSON now reloads straight into server RAM so autosave never overwrites manual edits!):\n• **Collapsible `::` Namespace Tree:** keys like `{roles::Steve::rank}` and `{coins::Alex}` automatically group into expandable folders (`roles → Steve → rank`) with item counts and color-coded types (`string`, `number`, `boolean`).\n• **Live Server RAM Sync:** displays BOTH **persistent `{var}`** and **temporary `{-var}`** variables live from server memory; **Live Watch** mode auto-refreshes values every 2 seconds.\n• **Instant Editing & Subtree Deletion:** filter tabs (`All`, `Persistent`, `Temp (-)`, `Lists (::)`), real-time search across keys & values, typed inspector (`string`/`number`/`boolean`), key rename, and whole-subtree deletion (`prefix::*` with confirmation) — edits take effect immediately and refresh live HUDs & 3D screens!\n• **Built-in Backups Modal:** inspect all `variables-*.json` snapshots, create a manual backup on demand, or restore any backup in 2 clicks with zero server restart."
    },
    example: {
      ru: `# Просто откройте variables/variables.json в проводнике Studio (F3 + \`)!
# Переменные с разделителем :: автоматически собираются в удобное дерево:
set {roles::%player%::rank} to "commander"
set {roles::%player%::level} to 5
set {-session::%player%::afk} to false
# В Менеджере переменных вы увидите обе ветки (roles и -session) в реальном времени!`,
      en: `# Simply open variables/variables.json in Studio Explorer (F3 + \`)!
# Variables separated with :: automatically group into a collapsible folder tree:
set {roles::%player%::rank} to "commander"
set {roles::%player%::level} to 5
set {-session::%player%::afk} to false
# Inside the Live Variables Manager you see both branches (roles & -session) live in RAM!`
    },
    since: "1.4.3", related: ["studio-universal-editor", "eff-set-var", "expr-variable", "expr-temp-variable"]
  },
  {
    id: "prop-hitbox-on-animate", category: "structures",
    name: { ru: "Анимированный хитбокс Geo-блока", en: "Animated Geo Block Hitbox" },
    syntax: [
      "hitbox_on_animate: true|false"
    ],
    desc: {
      ru: "Опциональное свойство в `define block` (**v1.4.4**, улучшено в **v1.4.6**, по умолчанию `false`). При `true` физический и визуальный хитбокс GeckoLib-блока автоматически пересчитывается с учётом позиций, поворотов и **масштаба** костей и двигается вслед за анимацией (прокси-коллайдеры в соседних клетках расставляются автоматически даже без ручного `hitbox: auto`).\n• **Удержание на последнем кадре и циклы (v1.4.6):** при `play block animation \"open\" at <блок> hold` (или при `\"loop\": \"hold_on_last_frame\"` в `.animation.json` — даже без слова `hold`!) твёрдый хитбокс **остаётся в позе последнего кадра** сколь угодно долго (включая перезаход и перезагрузку чанка), а освободившийся центральный проём двери становится полностью проходимым; в режиме цикла (`loop` / `\"loop\": true` / цикличная `idle_animation`) хитбокс непрерывно обновляется и плавно поднимает/выталкивает сущности.",
      en: "Optional property inside `define block` (**v1.4.4**, upgraded in **v1.4.6**, default `false`). When set to `true`, the GeckoLib block collision and selection hitbox dynamically tracks animated bone position, rotation, and **scale** (neighboring proxy colliders are placed automatically even without manually setting `hitbox: auto`).\n• **Hold-on-Last-Frame & Loop Persistence (v1.4.6):** with `play block animation \"open\" at <block> hold` (or `\"loop\": \"hold_on_last_frame\"` inside `.animation.json` — even without passing `hold`!), the solid hitbox **persists at the exact final keyframe pose** indefinitely (including across chunk reloads), while cleared doorway center cells become fully walkable; in loop mode (`loop` / `\"loop\": true` / looping `idle_animation`), the hitbox updates continuously and smoothly lifts or pushes entities."
    },
    example: {
      ru: `define block blast_door:
	name: "&7Гермодверь"
	model: "mymod:geo/blast_door.geo.json"
	animation: "mymod:animations/blast_door.animation.json"
	hitbox: auto
	hitbox_on_animate: true
	facing: horizontal`,
      en: `define block blast_door:
	name: "&7Blast Door"
	model: "mymod:geo/blast_door.geo.json"
	animation: "mymod:animations/blast_door.animation.json"
	hitbox: auto
	hitbox_on_animate: true
	facing: horizontal`
    },
    since: "1.4.4", related: ["struct-define-block"]
  },
  {
    id: "struct-multiseat-vehicle", category: "structures",
    name: { ru: "Многоместный транспорт и физика", en: "Multi-Seat Vehicles & Physics" },
    syntax: [
      "vehicle_type: car|boat|aircraft|hover",
      "seats: \"driver 0 0.8 0.6; passenger -0.6 0.8 -0.4 [shoot] [bone=seat_1]\"",
      "mount <rider> in <vehicle> [at seat <index|name> | as driver|passenger]",
      "dismount seat <index|name> from <vehicle>",
      "set driver of <vehicle> to <target>",
      "driver of <vehicle> | passengers of <vehicle> | seat of <entity> | seat count of <vehicle> | free seats of <vehicle>",
      "<entity> is [not] driver [of <vehicle>] | is [not] passenger [of <vehicle>] | <vehicle> has [no] free seat | is [not] driven"
    ],
    desc: {
      ru: "Расширенная система транспорта (**v1.4.4**, улучшено в **v1.4.5**) внутри `define entity`: поддержка нескольких посадочных мест (`driver`, `passenger`, стрелок `shoot`, привязка к кости `bone=...`), физические профили (`car`, `boat`, `aircraft`, `hover`) и точные параметры (`max_speed`, `reverse_speed`, `acceleration`, `braking`, `turn_speed`, `step_height`, `water_float`). В **v1.4.5** машины с `ai: vehicle` едут сами сразу из коробки по клавишам WASD/Space с плавной инерцией наката, держатся на воде при `water_float: true` и ищут безопасную точку высадки вокруг борта/кормы, а в Studio видны 3D-маркеры мест `D`/`P`/`G`.",
      en: "Expanded multi-seat vehicle system (**v1.4.4**, upgraded in **v1.4.5**) in `define entity`: define multiple seats (`driver`, `passenger`, `shoot`, optional `bone=...`), physics presets (`car`, `boat`, `aircraft`, `hover`), and tuning properties (`max_speed`, `reverse_speed`, `acceleration`, `braking`, `turn_speed`, `step_height`, `water_float`). **v1.4.5** makes `ai: vehicle` drive automatically out of the box from WASD/Space input with smooth momentum decay, unmanned water buoyancy (`water_float: true`), smart safe dismount probing around sides/rear, and live `D`/`P`/`G` 3D seat pins in Studio."
    },
    example: {
      ru: `define entity patrol_car:
	ai: vehicle
	vehicle_type: car
	seats: "driver -0.4 0.7 0.5; passenger 0.4 0.7 0.5; rear -0.4 0.7 -0.6 shoot"
	max_speed: 0.65
	reverse_speed: 0.28
	acceleration: 0.18
	braking: 0.32
	turn_speed: 4.8
	step_height: 1.1

on right click entity:
	if clicked-entity has free seat:
		mount player in clicked-entity
		send "&aВы сели на место: %seat%" to player`,
      en: `define entity patrol_car:
	ai: vehicle
	vehicle_type: car
	seats: "driver -0.4 0.7 0.5; passenger 0.4 0.7 0.5; rear -0.4 0.7 -0.6 shoot"
	max_speed: 0.65
	reverse_speed: 0.28
	acceleration: 0.18
	braking: 0.32
	turn_speed: 4.8
	step_height: 1.1

on right click entity:
	if clicked-entity has free seat:
		mount player in clicked-entity
		send "&aSeated at: %seat%" to player`
    },
    since: "1.4.4", related: ["define-entity"]
  },
  {
    id: "studio-live-linter", category: "commands",
    name: { ru: "Живой фоновый линтер Studio", en: "Studio Live Background Linter" },
    syntax: [
      "Studio Editor → Automatic real-time diagnostics (~200ms debounce) + Settings → Yellow linter toggle"
    ],
    desc: {
      ru: "Фоновый анализатор кода прямо при наборе текста в **ScriptCraft Studio** (**v1.4.4**, улучшен в **v1.4.6**): работает в отдельном daemon-потоке (200 мс дебаунс, 0 влияния на FPS). Подчёркивает красной волнистой линией ошибки парсера (`[ERROR]`) и незакрытые кавычки, жёлтой — дубликаты `define`, опечатки ключей, несуществующие функции, неинициализированные переменные и отсутствующие ресурсы (`[WARN]` / `[INFO]`).\n• **Тумблер «Жёлтый линтер» в Настройках Studio (v1.4.6):** включён по умолчанию; при выключении скрывает жёлтые предупреждения и инфо-подсказки (`[WARN]` / `[INFO]`), оставляя только критические красные ошибки `[ERROR]`.\n• **Точная привязка красной волнистой линии (v1.4.6):** исправлено смещение красного подчёркивания при вставке/удалении строк и при наличии старых сообщений от прошлого `/sc reload`.",
      en: "Real-time background code analyzer inside **ScriptCraft Studio** (**v1.4.4**, upgraded in **v1.4.6**): runs on a daemon thread (200ms debounce, zero FPS impact). Draws red squiggly underlines for parser errors (`[ERROR]`) and unclosed quotes, and yellow underlines for duplicate `define` IDs, property typos, undefined functions, unset variables, missing assets (`[WARN]`), and heavy loops (`[INFO]`).\n• **“Yellow linter” Settings Toggle (v1.4.6):** enabled by default; turning it off hides yellow `[WARN]` / `[INFO]` underlines and badges while keeping critical red `[ERROR]` diagnostics visible.\n• **Exact Red Squiggly Line Alignment (v1.4.6):** fixes stale line offsets while editing and prevents outdated `/sc reload` diagnostics from shifting onto the wrong line."
    },
    example: {
      ru: `# Откройте любой .sc файл в Studio — ошибки и предупреждения
# подчёркиваются волнистой линией ещё ДО /sc reload!
# Клик по бейджу внизу слева переносит курсор к следующей проблеме.`,
      en: `# Open any .sc file in Studio — errors and warnings are underlined
# with squiggly lines automatically BEFORE running /sc reload!
# Click the bottom-left badge to jump to the next diagnostic.`
    },
    since: "1.4.4", related: ["studio-universal-editor"]
  },
  {
    id: "region-atmosphere-global", category: "structures",
    name: { ru: "Глобальный регион __global__ и атмосфера / Пост-FX", en: "Global Region __global__ & Atmosphere / Post-FX" },
    syntax: [
      "define region __global__:",
      "fog_color | fog_start | fog_end | sky_color | ambient_light | light_tint",
      "weather: inherit|clear|rain|storm|snow|ash",
      "time: <0..24000>",
      "vignette | vignette_color | blur | grain | glitch | color_tint | tint_alpha | transition_time",
      "shake | sway | pulse | wave",
      "set screen filter for <player> [fog_color \"#RRGGBB\"] [fog_end N] [light_tint \"#RRGGBB\"] [vignette 0..1] [blur 0..1] [grain 0..1] [glitch 0..1] [tint \"#RRGGBB\"] [over 1.5s]",
      "clear screen filter for <player> [over 1s]"
    ],
    desc: {
      ru: "Поддержка мирового региона **`__global__`** (`shape: global`, приоритет `-1000`) с **каскадным наследованием флагов** (**v1.4.4**, доработано в **v1.4.6**): незаданный флаг наследуется из `__global__` или нижележащего региона. В **❖ Редакторе Studio** (`Регионы`) **`__global__` доступен всегда по умолчанию** с чистыми нетронутыми флагами (`inherit`) — он не добавляется в скрипт, пока вы не измените нужные параметры и не нажмёте «✓ В скрипт». Атмосфера и Пост-FX включают плавный рендер **`ambient_light`** и **`light_tint`**, визуальное затемнение суток (`time`), плавную радиальную виньетку, атмосферные частицы **`rain`** / **`storm`** (+ редкие вспышки молний), **`snow`** / **`ash`**, туман, небо, размытие, зерно, RGB-глитч и чипы активных эффектов прямо в редакторе регионов Studio.",
      en: "Introduces the world-wide **`__global__`** region (`shape: global`, default priority `-1000`) with **cascading flag inheritance** (**v1.4.4**, upgraded in **v1.4.6**): unset flags automatically inherit from `__global__` or lower-priority regions. Inside **Studio ❖ Editor** (`Regions`), **`__global__` is always present by default** with untouched (`inherit`) settings — nothing is written into your script until you change options and click “Apply to script”. Atmosphere & Post-FX include smooth **`ambient_light`**, **`light_tint`**, visual **`time`** darkness, a smooth radial vignette, sky-aware **`rain`** / **`storm`** particles (+ lightning flashes), **`snow`** / **`ash`**, fog/sky tinting, blur, film grain, RGB glitch, and live FX chips inside the Region Editor."
    },
    example: {
      ru: `define region __global__:
	world: any
	priority: -1000
	pvp: false
	explosions: false

define region rad_zone:
	shape: sphere
	center: 120 64 -80
	radius: 45
	priority: 20
	pvp: true
	fog_color: "#223318"
	fog_start: 6
	fog_end: 32
	weather: ash
	vignette: 0.45
	vignette_color: "#0A1405"
	grain: 0.25
	glitch: 0.12
	transition_time: 2.0`,
      en: `define region __global__:
	world: any
	priority: -1000
	pvp: false
	explosions: false

define region rad_zone:
	shape: sphere
	center: 120 64 -80
	radius: 45
	priority: 20
	pvp: true
	fog_color: "#223318"
	fog_start: 6
	fog_end: 32
	weather: ash
	vignette: 0.45
	vignette_color: "#0A1405"
	grain: 0.25
	glitch: 0.12
	transition_time: 2.0`
    },
    since: "1.4.4", related: ["struct-define-region","screen-motion"]
  },
  {
    id: "screen-motion", category: "effects",
    name: { ru: "Эффекты и движение экрана", en: "Screen effects and motion" },
    syntax: [
      "set screen filter for <target> [shake 0..1] [sway 0..1] [pulse 0..1] [wave 0..1] [over 1s]",
      "set screen filter for <target> [blur 0..1] [grain 0..1] [vignette 0..1] [glitch 0..1] [light_tint \"#RRGGBB\"] [over 1s]",
      "clear screen filter for <target> [over 1s]"
    ],
    desc: {
      ru: "В Studio откройте «Регионы» → «Анимации экрана». Выберите обычный регион или `__global__` для всего мира. Сочетайте четыре эффекта с силой от 0 до 1.\n• `shake` даёт быструю тряску, `sway` плавно покачивает кадр.\n• `pulse` меняет приближение, `wave` искажает изображение волнами.\n• `blur` размывает кадр, `grain` добавляет плёночное зерно, `vignette` затеняет края, `glitch` смещает полосы кадра и цветовые каналы. Оттенок `light_tint` сохраняет чёрный цвет теней.\n\nДля отдельного игрока перечислите нужные эффекты в одной команде. Каждый вызов `set screen filter` заменяет предыдущий фильтр и временно перекрывает атмосферу региона. Параметр `over` задаёт время перехода. Команда `clear screen filter` возвращает настройки текущего региона.",
      en: "In Studio, open Regions → Screen motion. Choose a local region or `__global__` for the entire world. Combine four effects with strengths from 0 to 1.\n• `shake` adds rapid movement and `sway` gently rocks the view.\n• `pulse` varies zoom and `wave` ripples the image.\n• `blur` softens the scene, `grain` adds film noise, `vignette` shades the edges and `glitch` shifts horizontal bands and color channels. The `light_tint` filter keeps blacks black.\n\nFor an individual player, combine effects in one command. Each `set screen filter` replaces the previous filter and overrides the region atmosphere. The `over` parameter controls transition time. Use `clear screen filter` to restore the current region settings."
    },
    example: `define region __global__:
    shape: global
    grain: 0.12
    vignette: 0.3
    sway: 0.08

on join:
    set screen filter for player shake 0.15 pulse 0.2 blur 0.25 light_tint "#A0DFFF" over 0.5s
    wait 2 seconds
    clear screen filter for player over 1s`,
    since: "1.4.7", related: ["region-atmosphere-global","hud-dynamic"]
  },
  {
    id: "eff-moving-structures", category: "effects",
    name: { ru: "Плавные движущиеся конструкции (двери / лифты)", en: "Smooth Moving Structures (Doors / Elevators)" },
    syntax: [
      "create structure \"<id>\" from <pos1> to <pos2> [anchor <pos>]",
      "move structure \"<id>\" to <pos | ~dx ~dy ~dz> [over <duration> | speed <blocks_per_sec>] [easing linear|smooth|ease_in|ease_out|ease_in_out] [and place]",
      "move structure \"<id>\" by <dx> <dy> <dz> [over <duration> | speed <blocks_per_sec>] [easing ...] [and place]",
      "rotate structure \"<id>\" by <degrees> [around x|y|z] [over <duration> | speed <deg_per_sec>] [easing ...] [and place]",
      "stop structure \"<id>\"",
      "place structure \"<id>\"  |  remove structure \"<id>\" [place]",
      "if structure \"<id>\" is [not] moving  |  if structure \"<id>\" exists | does not exist"
    ],
    desc: {
      ru: "Захватывает область блоков (включая NBT сундуков, табличек и Geo-блоков!) в виртуальную 3D-конструкцию (**v1.4.4**, капитально переработано в **v1.5.5**) и плавно перемещает/вращает её без мерцания и с реальным освещением каждой ячейки:\n• **Настоящая по-блочная твёрдая коллизия и плавный лифт (v1.5.5):** через `EntityMovingStructureMixin` каждый твёрдый блок конструкции получает свой точный `VoxelShape` на клиенте и на сервере — игроки больше не проваливаются сквозь лифт и свободно стоят **внутри закрытой кабины со стенами и крышей**. При движении вверх, вниз (с приклейкой к полу без подпрыгивания и урона от падения!), вбок и при повороте игрок плавно едет в синхронном шаге с рендером, без рывков и без анти-флай киков сервера.\n• **Точная скорость и относительные координаты (v1.5.5):** исправлены склеенные длительности (`2s`, `3.5s`, `40t`, `500ms`) и `~`-координаты в `move structure ... to ~0 ~12 ~0` (теперь отсчитываются от текущей позиции конструкции!). Добавлены относительное смещение **`by <dx> <dy> <dz>`** и постоянная скорость **`speed <блоков/сек>`** (или `град/сек` для `rotate structure`).\n• **Мгновенная бесшовная установка блоков `and place` (v1.5.5):** добавьте `and place` (или `place`) в конец `move structure` / `rotate structure` — конструкция сама мгновенно вернёт реальные блоки (вместе с NBT) в тик прибытия, а клиент плавно уберёт виртуальный рендер сразу после материализации чанка без задержки и без мерцания! Также доступны `stop structure \"<id>\"`, `structure \"<id>\" is [not] moving` и `structure \"<id>\" exists`.",
      en: "Captures a block region (including BlockEntity NBT for chests, signs, and Geo blocks) into a virtual 3D structure (**v1.4.4**, overhauled in **v1.5.5**) and smoothly moves/rotates it with zero flicker and real per-cell block/sky lighting:\n• **True Per-Cell Solid Collision & Smooth Elevator Riding (v1.5.5):** `EntityMovingStructureMixin` injects each solid block's exact `VoxelShape` on both client and server — players no longer clip through moving platforms and can ride safely **inside enclosed cabins with walls and roofs**. Client and server carry players smoothly upward, downward (glued to descending floors with zero bounce or fall damage), sideways, and around rotation in lockstep with rendering and anti-fly grace.\n• **Accurate Speed & Relative Movement (v1.5.5):** fixed glued durations (`2s`, `3.5s`, `40t`, `500ms`) and `~` offsets in `move structure ... to ~0 ~12 ~0` (now relative to the structure's current position!). Added relative **`by <dx> <dy> <dz>`** and constant **`speed <blocks/sec>`** (or `deg/sec` for `rotate structure`).\n• **Instant Flicker-Free Auto-Placement (`and place`, v1.5.5):** append `and place` (or `place`) to `move structure` / `rotate structure` to materialize real blocks (with NBT) on the exact arrival tick while the client holds the visual overlay until the real chunk updates — zero delay and zero flicker. Also supports `stop structure \"<id>\"`, `structure \"<id>\" is [not] moving`, and `structure \"<id>\" exists`."
    },
    example: {
      ru: `# Плавный лифт с кабиной, постоянной скоростью 3 бл/с и мгновенной установкой блоков (v1.5.5)
command /elevator:
	create structure "lift_a" from 10 60 10 to 13 64 13
	move structure "lift_a" by 0 12 0 speed 3.0 easing smooth and place
	wait 6 seconds
	create structure "lift_a" from 10 72 10 to 13 76 13
	move structure "lift_a" by 0 -12 0 speed 3.0 easing ease_in_out and place`,
      en: `# Smooth enclosed elevator at constant 3 blocks/sec with instant arrival placement (v1.5.5)
command /elevator:
	create structure "lift_a" from 10 60 10 to 13 64 13
	move structure "lift_a" by 0 12 0 speed 3.0 easing smooth and place
	wait 6 seconds
	create structure "lift_a" from 10 72 10 to 13 76 13
	move structure "lift_a" by 0 -12 0 speed 3.0 easing ease_in_out and place`
    },
    since: "1.4.4", related: ["prop-hitbox-on-animate"]
  },
  {
    id: "struct-define-attribute", category: "structures",
    name: { ru: "Атрибуты и дополнительная броня (define attribute)", en: "Attributes and extra armor (define attribute)" },
    syntax: [
      "define attribute <id>:",
      "    target: players | mobs | all",
      "    type: number",
      "    min: 0",
      "    max: 20",
      "    default: 20",
      "    regen: 0",
      "    delay: 0",
      "attribute \"<id>\" of <entity>",
      "attribute_max \"<id>\" of <entity>  |  max [of] attribute \"<id>\" of <entity>  |  attribute \"<id>\" max of <entity>",
      "attribute_min \"<id>\" of <entity>  |  min [of] attribute \"<id>\" of <entity>  |  attribute \"<id>\" min of <entity>",
      "set|add|remove|reset attribute \"<id>\" of <entity> [to|by <number>]",
      "set|add|remove|reset attribute_max \"<id>\" of <entity> [to|by <number>]   (also: max [of] attribute)",
      "set|add|remove|reset attribute_min \"<id>\" of <entity> [to|by <number>]   (also: min [of] attribute)",
      "add <number> to [max|min] attribute \"<id>\" of <entity>   |   remove <number> from [max|min] attribute \"<id>\" of <entity>",
      "reset all attribute \"<id>\" of <entity>"
    ],
    desc: {
      ru: "Studio → Редактор → Атрибуты. Двигайте курсор по полосе, чтобы увидеть восстановление за первую минуту.\n• **Регистрация в настоящем реестре `ATTRIBUTES` (v1.4.9):** каждый `define attribute <id>` регистрируется как настоящий Minecraft/Forge-атрибут `scriptcraft:<id>` (или `<ns>:<id>`, если задан свой namespace) — работает с ванильной командой `/attribute @s scriptcraft:<id> get|base set|modifier add`, модификаторами предметов (`AttributeModifiers`) и сетевой синхронизацией без перезапуска клиента при `/sc reload`.\n• **Персональные `value`, `min` и `max` у каждой сущности (v1.4.9):** параметры `min`, `max` и `default` в `define attribute` задают **глобальные значения по умолчанию**. У каждого игрока или моба хранятся свои собственные текущие значение, минимум и максимум (сохраняются после респавна и смены измерения). Выражения `attribute`, `attribute_max` (`max attribute`) и `attribute_min` (`min attribute`) всегда читают **персональные** показатели конкретной сущности, а не глобальные константы. Команды `set`/`add`/`remove`/`reset` для `attribute_max` и `attribute_min` меняют границы только этой сущности (с автоматическим пережатием текущего значения в новые границы); `reset attribute` сбрасывает значение с сохранением персональных границ, а `reset all attribute` сбрасывает всё к глобальным значениям из `define attribute`.\n• Цели — игроки (`players`, по умолчанию), мобы (`mobs`) или все живые сущности (`all`). Для неподходящей цели чтение возвращает 0, запись пропускается. `regen` задаёт скорость восстановления в единицах за игровую секунду, `delay` — паузу в секундах после записи.\n• **Мгновенное автообновление в HUD (v1.4.9):** выражения `attribute`, `attribute_max` и `attribute_min` работают напрямую и в `bar` (`value` / `max` / `text`), и в `text` / `slot text` HUD (в том числе через `%attribute \"<id>\" of player%`), автоматически обновляя HUD в тот же тик при записи из скрипта, регенерации, изменении через ванильный `/attribute` или модификаторе предмета.",
      en: "Studio → Editor → Attributes. Move the pointer across the bar to preview recovery over the first minute.\n• **Real Forge `ATTRIBUTES` registry registration (v1.4.9):** every `define attribute <id>` is registered as a genuine Minecraft/Forge `Attribute` (`scriptcraft:<id>`, or `<ns>:<id>` when namespaced) — compatible with vanilla `/attribute @s scriptcraft:<id> get|base set|modifier add`, item `AttributeModifiers`, hot `/sc reload`, and client multiplayer handshake without restarting.\n• **Per-entity `value`, `min`, and `max` (v1.4.9):** `min`, `max`, and `default` inside `define attribute` act as **global defaults**. Each player or living entity keeps its own independent value, minimum, and maximum (preserved across respawn and dimension changes). Expressions `attribute`, `attribute_max` (`max attribute`), and `attribute_min` (`min attribute`) always read that entity's **per-entity** bounds and value rather than global constants. Use `set`/`add`/`remove`/`reset` on `attribute_max` or `attribute_min` to adjust an entity's personal bounds (re-clamping current value automatically); `reset attribute` resets only the value while keeping personal bounds, and `reset all attribute` resets value, min, and max back to global defaults.\n• Targets: `players` (default), `mobs`, or `all` living entities. Ineligible targets read as 0 and ignore writes. `regen` is recovery per game second and `delay` is the pause in seconds after a write.\n• **Instant same-tick HUD updates (v1.4.9):** `attribute`, `attribute_max`, and `attribute_min` work live inside HUD `bar` (`value` / `max` / `text`) as well as HUD `text` and `slot text` (`%attribute \"<id>\" of player%`), refreshing automatically on the same tick on script writes, regeneration, vanilla `/attribute` edits, or item modifiers."
    },
    example: {
      ru: `define attribute armor:
	target: players
	min: 0
	max: 20
	default: 20
	regen: 1
	delay: 4

on join:
	create hud "armor_hud" for player:
		bar "armor" value attribute "armor" of player max attribute_max "armor" of player bar_style ring thickness 5 at 8 -44 size 42x42 anchor bottom_left color #38BDF8 color2 #0284C7 text "&f%value%/%max%" shadow smooth trail design nanovg
		text "&bБроня: &f%attribute \"armor\" of player% / %attribute_max \"armor\" of player%" at 56 -30 anchor bottom_left shadow

# Персональный максимум и минимум брони для конкретного игрока (глобальный max=20 остаётся у остальных!)
command /upgrade_armor:
	trigger:
		add 10 to attribute_max "armor" of player
		set attribute_min "armor" of player to 5
		reset attribute "armor" of player
		send "&aНовый диапазон брони: &f%attribute_min \"armor\" of player%..%attribute_max \"armor\" of player% &7(сейчас %attribute \"armor\" of player%)"`,
      en: `define attribute armor:
	target: players
	min: 0
	max: 20
	default: 20
	regen: 1
	delay: 4

on join:
	create hud "armor_hud" for player:
		bar "armor" value attribute "armor" of player max attribute_max "armor" of player bar_style ring thickness 5 at 8 -44 size 42x42 anchor bottom_left color #38BDF8 color2 #0284C7 text "&f%value%/%max%" shadow smooth trail design nanovg
		text "&bArmor: &f%attribute \"armor\" of player% / %attribute_max \"armor\" of player%" at 56 -30 anchor bottom_left shadow

# Per-player max & min armor cap (other players keep global max=20!)
command /upgrade_armor:
	trigger:
		add 10 to attribute_max "armor" of player
		set attribute_min "armor" of player to 5
		reset attribute "armor" of player
		send "&aNew armor range: &f%attribute_min \"armor\" of player%..%attribute_max \"armor\" of player% &7(now %attribute \"armor\" of player%)"`
    },
    since: "1.4.7", related: ["hud-bar", "studio-universal-editor"]
  },
  {
    id: "struct-define-keybind", category: "structures",
    name: {
      ru: "Свои настройки управления и живое чтение биндов клавиш/мыши (define keybind)",
      en: "Custom Controls Keybinds & Live Key/Mouse Bind Queries (define keybind)"
    },
    syntax: [
      "define keybind \"<id>\":\n\tname: \"<display name>\"\n\tcategory: \"<category>\"\n\tdefault: <key | mouse_left|mouse_right|mouse_middle|mouse_4..8 | key.keyboard.* | none>\n\tin_gui: false | true",
      "on keybind [press] \"<id>\" [in screen \"<name>\"]:",
      "on keybind release \"<id>\" [in screen \"<name>\"]:",
      "on keybind hold \"<id>\" [in screen \"<name>\"]:",
      "%keybind:<id>%   |   %keybind_short:<id>%   |   %keybind_code:<id>%   |   %key:<id>%",
      "keybind \"<id>\" [of <player>]   |   short keybind \"<id>\" [of <player>]   |   keybind code \"<id>\" [of <player>]",
      "all keybinds [of <player>]",
      "keybind \"<id>\" is [not] pressed [by <player>]   |   <player> is [not] pressing keybind \"<id>\""
    ],
    desc: {
      ru: "Позволяет добавлять собственные пункты управления прямо в ванильное меню **«Настройки → Управление → Назначение клавиш»** без перезапуска игры, а также **в реальном времени узнавать, на какую клавишу или кнопку мыши у игрока назначен ЛЮБОЙ бинд** (ванильный, любого стороннего мода или кастомный `define keybind`)!\n• **Свои привязки в ванильных Настройках (`define keybind`):**\n  - `name` — отображаемое название в списке «Назначение клавиш» (поддерживает кириллицу и UTF-8);\n  - `category` — заголовок категории в «Управлении» (по умолчанию `ScriptCraft`);\n  - `default` — кнопка по умолчанию: любая клавиша клавиатуры (`f`, `r`, `space`, `lalt`, `tab`, `f1`..`f12`), кнопка мыши (`mouse_left`/`lmb`, `mouse_right`/`rmb`, `mouse_middle`/`mmb`, `mouse_4`/`m4`..`mouse_8`), системный код (`key.keyboard.v`, `key.mouse.4`) или `none`;\n  - `in_gui: true|false` — срабатывать ли при открытом GUI-экране (по умолчанию `false`).\n  - Переназначения игрока (включая мышь и модификаторы `Shift`/`Ctrl`/`Alt`) автоматически сохраняются в `config/scriptcraft-keybinds.properties` и мгновенно обновляются при `/sc reload`.\n• **События и условие:** `on keybind \"<id>\":`, `on keybind release \"<id>\":`, `on keybind hold \"<id>\":` (срабатывают независимо от того, на какую клавишу или кнопку мыши игрок перебиндил действие!). Доступные плейсхолдеры: `%keybind%`, `%key%`, `%key_short%`, `%key_code%`, `%screen%`. Условие `player is pressing keybind \"<id>\"` / `keybind \"<id>\" is pressed` проверяет удержание.\n• **Мгновенное чтение ЛЮБОГО бинда в HUD, GUI, 3D-экранах и вейпоинтах (0 мс на клиенте!):**\n  - `%keybind:<id>%` (алиас `%key:<id>%`) — локализованное имя текущей кнопки игрока (например `E`, `Правая кнопка`, `Button 4`, `Space`, `ALT + F`);\n  - `%keybind_short:<id>%` — компактный бейдж для HUD (`LMB`, `RMB`, `MMB`, `M4`, `M5`, `LShift`, `LCtrl`, `LAlt`, `Space`, `Tab`, `F`, `-`);\n  - `%keybind_code:<id>%` — системный код Minecraft (`key.keyboard.f`, `key.mouse.right`, `key.mouse.4`).\n  - Вычисляется напрямую из `mc.options.keyMappings` каждый кадр — как только игрок сменил кнопку в Настройках, все HUD, GUI и 3D-экраны обновляются мгновенно!\n  - Работает с **любыми ID**: ванильными (`key.inventory`, `key.use`, `key.attack`, `key.sprint`, `key.sneak`, `key.swapOffhand`, `key.hotbar.1` или коротко `inventory`, `use`), **любого установленного мода** (`key.push_to_talk`, `key.voice_chat`, `key.jei.showRecipe` и т.д.) и вашими `define keybind` (`flashlight` или `key.scriptcraft.flashlight`).\n• **Серверные выражения и поиск ID модовых клавиш:** `keybind \"<id>\" of player`, `short keybind \"<id>\" of player`, `keybind code \"<id>\" of player` и `all keybinds of player` автоматически синхронизируются с клиента при входе и каждом изменении в «Управлении» — через `loop all keybinds of player:` можно легко вывести точные ID клавиш любого установленного мода.",
      en: "Adds custom control entries directly inside Minecraft's vanilla **Options → Controls → Key Binds** screen without restarting, and lets you **query ANY bound key or mouse button in real time by ID** — vanilla, any third-party mod, or custom `define keybind`!\n• **Custom Controls Entries (`define keybind`):**\n  - `name` — display label shown in Key Binds;\n  - `category` — section header in Key Binds (default `ScriptCraft`);\n  - `default` — default keyboard key (`f`, `r`, `space`, `lalt`, `tab`, `f1`..`f12`), mouse button (`mouse_left`/`lmb`, `mouse_right`/`rmb`, `mouse_middle`/`mmb`, `mouse_4`/`m4`..`mouse_8`), raw key code (`key.keyboard.v`, `key.mouse.4`), or `none`;\n  - `in_gui: true|false` — whether the bind fires while a GUI screen is open (default `false`).\n  - Player rebinds (including mouse buttons and Forge `Shift`/`Ctrl`/`Alt` modifiers) persist automatically in `config/scriptcraft-keybinds.properties` and hot-reload on `/sc reload`.\n• **Events & Condition:** `on keybind \"<id>\":`, `on keybind release \"<id>\":`, `on keybind hold \"<id>\":` fire no matter which key or mouse button the player rebounds the control to. Placeholders: `%keybind%`, `%key%`, `%key_short%`, `%key_code%`, `%screen%`. Check held state with `player is pressing keybind \"<id>\"` or `keybind \"<id>\" is pressed`.\n• **Zero-Latency Real-Time Queries in HUD, GUI, 3D Screens & Waypoints:**\n  - `%keybind:<id>%` (alias `%key:<id>%`) — localized display name of the bound key or mouse button (e.g. `E`, `Right Button`, `Button 4`, `Space`, `ALT + F`);\n  - `%keybind_short:<id>%` — compact HUD badge (`LMB`, `RMB`, `MMB`, `M4`, `M5`, `LShift`, `LCtrl`, `LAlt`, `Space`, `Tab`, `F`, `-`);\n  - `%keybind_code:<id>%` — raw Minecraft key code (`key.keyboard.f`, `key.mouse.right`, `key.mouse.4`).\n  - Evaluated straight from `mc.options.keyMappings` every render frame — the instant a player rebinds a key in Controls, every HUD, GUI, and 3D screen updates immediately!\n  - Works with **any ID**: vanilla (`key.inventory`, `key.use`, `key.attack`, `key.sprint`, `key.sneak`, `key.swapOffhand`, `key.hotbar.1`, or short `inventory`, `use`), **any installed mod** (`key.push_to_talk`, `key.voice_chat`, `key.jei.showRecipe`, etc.), and your own `define keybind` entries (`flashlight` or `key.scriptcraft.flashlight`).\n• **Server Expressions & Mod Keybind Discovery:** `keybind \"<id>\" of player`, `short keybind \"<id>\" of player`, `keybind code \"<id>\" of player`, and `all keybinds of player` stay live-synced from the client on join and on every Controls edit — run `loop all keybinds of player:` to inspect exact keybind IDs from any installed mod."
    },
    example: {
      ru: `# 1. Регистрируем свои элементы управления в ванильных Настройках -> Управление
define keybind "flashlight":
	name: "Включить фонарик"
	category: "Мой RP-сервер"
	default: f

define keybind "radio_ptt":
	name: "Рация (удержание)"
	category: "Мой RP-сервер"
	default: mouse_4

# 2. Обрабатываем нажатие и удержание — работает даже если игрок перебиндил на другую клавишу или мышь!
on keybind "flashlight":
	send actionbar "&eФонарик переключён &7([%key_short%])" to player

on keybind "radio_ptt":
	send actionbar "&a● Рация активна &7(%key%)" to player

on keybind release "radio_ptt":
	send actionbar "&7○ Рация выключена" to player

# 3. Живой HUD с мгновенным обновлением клавиш (кастомных, ванильных и сторонних модов!)
on join:
	create hud "controls_hint" for player:
		box at -10 -10 anchor bottom_right size 175x64 color #CC0F172A border #FF38BDF8 radius 6 design nanovg layer 0
		text "&e[%keybind_short:flashlight%] &fФонарик" at -18 -56 anchor bottom_right align right shadow layer 1
		text "&a[%keybind_short:radio_ptt%] &fРация" at -18 -42 anchor bottom_right align right shadow layer 1
		text "&b[%keybind_short:key.inventory%] &fИнвентарь  &7| &d[%keybind_short:key.use%] &fДействие" at -18 -28 anchor bottom_right align right shadow layer 1
		text "&6[%keybind_short:key.push_to_talk%] &fГолосовой чат (мод)" at -18 -14 anchor bottom_right align right shadow layer 1

# 4. Поиск ID всех привязок клиента (включая любые установленные моды!)
command /mykeys [text]:
	trigger:
		set {_q} to "%arg-1%"
		send "&bНайденные ID привязок:" to player
		loop all keybinds of player:
			if {_q} is "" or loop-value contains {_q}:
				set {_k} to short keybind loop-value of player
				send "&7- &f%loop-value% &8-> &e[%{_k}%]" to player`,
      en: `# 1. Register custom controls inside vanilla Options -> Controls -> Key Binds
define keybind "flashlight":
	name: "Toggle Flashlight"
	category: "My RP Server"
	default: f

define keybind "radio_ptt":
	name: "Radio Push-to-Talk"
	category: "My RP Server"
	default: mouse_4

# 2. Handle press & release regardless of which key or mouse button the player bound it to
on keybind "flashlight":
	send actionbar "&eFlashlight toggled &7([%key_short%])" to player

on keybind "radio_ptt":
	send actionbar "&a● Radio transmitting &7(%key%)" to player

on keybind release "radio_ptt":
	send actionbar "&7○ Radio off" to player

# 3. Real-time HUD showing custom, vanilla, and third-party mod keybinds (updates instantly on rebind!)
on join:
	create hud "controls_hint" for player:
		box at -10 -10 anchor bottom_right size 175x64 color #CC0F172A border #FF38BDF8 radius 6 design nanovg layer 0
		text "&e[%keybind_short:flashlight%] &fFlashlight" at -18 -56 anchor bottom_right align right shadow layer 1
		text "&a[%keybind_short:radio_ptt%] &fRadio" at -18 -42 anchor bottom_right align right shadow layer 1
		text "&b[%keybind_short:key.inventory%] &fInventory  &7| &d[%keybind_short:key.use%] &fUse" at -18 -28 anchor bottom_right align right shadow layer 1
		text "&6[%keybind_short:key.push_to_talk%] &fVoice Chat (mod)" at -18 -14 anchor bottom_right align right shadow layer 1

# 4. Discover exact keybind IDs from vanilla and any installed mod on the client
command /mykeys [text]:
	trigger:
		set {_q} to "%arg-1%"
		send "&bMatching keybind IDs:" to player
		loop all keybinds of player:
			if {_q} is "" or loop-value contains {_q}:
				set {_k} to short keybind loop-value of player
				send "&7- &f%loop-value% &8-> &e[%{_k}%]" to player`
    },
    since: "1.5.8", related: ["event-key", "hud-dynamic", "eff-open-screen", "vanilla-ui-replace"]
  },
  {
    id: "struct-define-particle", category: "structures",
    name: { ru: "Кастомные частицы и FX Studio (define particle)", en: "Custom Particles & FX Studio (define particle)" },
    syntax: [
      "define particle <id>:\n\tshape: point|sphere|ring|helix|beam|line|orbit|cone|box|burst\n\tplay_mode: once | loop | burst\n\tduration: <sec>\n\toffset: <dx dy dz>\n\tlocal_space: true | false",
      "play|spawn vfx \"<id>\" [at <target|loc|x y z>] [to <target|loc|x y z>] [once|loop|burst] [for <time>] [id \"<instance>\"] [offset <dx dy dz>] [bone \"<name>\"] [count <N>] [rate <R>] [speed <M>] [radius <R>] [color <#HEX>] [color_end <#HEX>] [scale <S>]",
      "attach vfx \"<id>\" to <target|x y z> [bone \"<name>\"] [once|loop] [for <time>] [to <dest>] [offset <dx dy dz>] [id \"<instance>\"]",
      "stop|detach vfx \"<id_or_instance>\" [on|from <target|x y z>]",
      "stop|detach [all] vfx on|from <target>   |   clear vfx [of <target>]"
    ],
    desc: {
      ru: "Система кастомных VFX-частиц и анимированных эмиттеров (**v1.4.4**, капитально переработана в **v1.5.6**) с живым 3D-превьювером **FX Studio** (`❖ Редактор` → `FX`).\n• **Режимы воспроизведения как у анимаций (`play_mode`)**:\n  — **`once`** — проигрывает эмиттер `duration` секунд (или `for <время>`) и автоматически завершается;\n  — **`loop`** — бесконечный цикл до `stop vfx \"<id>\"` (или `for <время>`);\n  — **`burst`** — мгновенный разовый залп из `count` частиц.\n• **Куда летят частицы (`to <X Y Z | лок | цель>`)**: направляет поток частиц из точки старта прямо в указанную координату, локацию `{dest}` или на движущуюся живую сущность/игрока (идеально для лучей, плазмы, передачи энергии и магических потоков — особенно с формой `shape: line`).\n• **Новые формы и параметры**: формы `line` (направленный поток A → B) и `orbit` (орбитальное вращение вокруг центра), смещение точки спавна `offset: dx dy dz`, вращение `offset` и `velocity` по взгляду сущности `local_space: true`, именованные инстансы `id \"<имя>\"` с точечной остановкой `stop vfx \"<имя>\"`.\n• **Физика 1-в-1 и живой тест в FX Studio**: гравитация и вращение спрайтов в мире совпадают 1:1 с FX Studio, а в тулбаре редактора появились режимы превью `1×` / `∞` / `Залп` и кнопка **`▶ В мире`** для мгновенного живого теста прямо перед глазами игрока без `/sc reload`!",
      en: "Custom VFX particle & animated emitter system (**v1.4.4**, overhauled in **v1.5.6**) paired with the live 3D **FX Studio** (`❖ Editor` → `FX`).\n• **Animation-Style Playback Modes (`play_mode`)**:\n  — **`once`** — plays the emitter for `duration` seconds (or `for <time>`) and stops automatically;\n  — **`loop`** — loops continuously until `stop vfx \"<id>\"` (or an optional `for <time>`);\n  — **`burst`** — fires an instant single burst of `count` particles.\n• **Directed Flight (`to <X Y Z | loc | target>`)**: streams particles directly from the origin to coordinates, a `{dest}` location variable, or a live moving entity/player (ideal for lasers, beams, energy transfer, and spell streams — especially with `shape: line`).\n• **New Shapes & Controls**: `line` (A → B stream) and `orbit` (orbital swirl), spawn point `offset: dx dy dz`, entity-yaw `local_space: true`, named instances `id \"<name>\"` with targeted `stop vfx \"<name>\"`.\n• **1:1 World Physics & Live FX Studio Test**: in-world gravity and sprite spin match FX Studio 1:1, and the FX Studio toolbar adds `1×` / `∞` / `Burst` preview modes plus a **`▶ World`** button to test the live effect right in front of your eyes without `/sc reload`!"
    },
    example: {
      ru: `define particle energy_stream:
	shape: line
	play_mode: once
	duration: 2.0
	count: 14
	rate: 30
	lifetime: 0.65
	radius: 0.2
	color_start: "#38BDF8"
	color_end: "#A78BFA"
	size_start: 0.24
	size_end: 0.05
	glow: true

define particle portal_orbit:
	shape: orbit
	play_mode: loop
	rate: 22
	lifetime: 1.4
	radius: 1.1
	color_start: "#22C55E"
	color_end: "#38BDF8"
	size_start: 0.22
	size_end: 0.04
	glow: true

command /cast_beam:
	# 1. Проиграть один раз (once) в сторону цели в прицеле (или координат)
	play vfx "energy_stream" at player bone "right_arm" to targeted entity once for 2 seconds speed 1.4
	# 2. Запустить зацикленный орбитальный эффект с именем и выключить его через 5 сек
	play vfx "portal_orbit" at player loop id "portal_1" offset 0 0.8 0
	wait 5 seconds
	stop vfx "portal_1"`,
      en: `define particle energy_stream:
	shape: line
	play_mode: once
	duration: 2.0
	count: 14
	rate: 30
	lifetime: 0.65
	radius: 0.2
	color_start: "#38BDF8"
	color_end: "#A78BFA"
	size_start: 0.24
	size_end: 0.05
	glow: true

define particle portal_orbit:
	shape: orbit
	play_mode: loop
	rate: 22
	lifetime: 1.4
	radius: 1.1
	color_start: "#22C55E"
	color_end: "#38BDF8"
	size_start: 0.22
	size_end: 0.04
	glow: true

command /cast_beam:
	# 1. Play once from the player's right arm toward the aimed entity
	play vfx "energy_stream" at player bone "right_arm" to targeted entity once for 2 seconds speed 1.4
	# 2. Start a named looped orbital emitter and stop it after 5 seconds
	play vfx "portal_orbit" at player loop id "portal_1" offset 0 0.8 0
	wait 5 seconds
	stop vfx "portal_1"`
    },
    since: "1.4.4", related: ["studio-universal-editor", "eff-particle"]
  },
  {
    id: "screen-drag-groups", category: "screen",
    name: { ru: "Группы элементов и Drag & Drop (group / draggable / offset)", en: "Element Groups & Drag & Drop (group / draggable / offset)" },
    syntax: [
      "<element ...> group \"<name>\" [draggable [true|false]] [drag_handle]",
      "set offset of screen group \"<name>\" [for <target>] to <dx> <dy>",
      "move screen group \"<name>\" [for <target>] by <dx> <dy>",
      "set offset of hud [group] \"<name>\" [for <target>] to <dx> <dy>",
      "move hud group \"<name>\" [for <target>] by <dx> <dy>",
      "drag x|y of \"<group_or_id>\" [of <target>]",
      "offset x|y of \"<group_or_id>\" [of <target>]"
    ],
    desc: {
      ru: "Позволяет объединять любые элементы `open screen` и `create hud` в логические группы (`group \"<имя>\"`) и разрешать игрокам перетаскивать их мышью в реальном времени (**v1.5.0**):\n• **`draggable`**: делает элемент или всю его группу перетаскиваемой (окно плавно двигается вместе с полями ввода, кнопками и списками, не выходя за границы экрана; клики по кнопкам, полям `input`, ползункам и скроллбару продолжают работать).\n• **`drag_handle`**: если у одного элемента в группе указан `drag_handle` (например, у заголовка окна), перетаскивать группу можно только за него.\n• **Синхронизация GUI ↔ HUD и сохранение позиции**: команды `set offset of screen group` и `set offset of hud` идемпотентно задают смещение группы (переживает `update screen`, повторный `create hud` и живое автообновление списков), а выражения `drag x of \"...\"` / `drag y of \"...\"` возвращают итоговое смещение игрока для сохранения в переменные.\n• **В редакторе Слоёв Studio**: элементы с одинаковым `group` автоматически группируются в сворачиваемые папки с блокировкой, скрытием и переключением `draggable` на всю группу.",
      en: "Groups any `open screen` or `create hud` elements into logical containers (`group \"<name>\"`) and lets players drag them smoothly at runtime (**v1.5.0**):\n• **`draggable`**: enables mouse dragging on an element or its entire group (buttons, inputs, lists, and frames glide together clamped to screen bounds while interactive inputs, buttons, sliders, and list scrollbars keep working normally).\n• **`drag_handle`**: when set on a group member (such as a window title bar), only that handle starts dragging the group.\n• **GUI ↔ HUD Position Sync & Persistence**: `set offset of screen group` and `set offset of hud` idempotently shift groups (surviving `update screen`, repeated `create hud`, and live list refreshes), while `drag x of \"...\"` and `drag y of \"...\"` read the player's cumulative offset for variable storage.\n• **In Studio Layers Dock**: grouped elements appear inside collapsible folder rows with group-wide lock, visibility, and drag toggles."
    },
    example: {
      ru: `command /panel:
	open screen "Заметки" to player no dim:
		box at 0 0 size 200x120 color #E60D1322 border #FF38BDF8 radius 6 layer 0 id bg group "notes" draggable design nanovg
		text "&b✥ Заметки (тяни за шапку)" at 0 -48 size 188x14 layer 1 id hdr group "notes" drag_handle design nanovg
		button "Закрыть" at 0 42 size 70x16 layer 2 id btn_close close group "notes" design nanovg
	if {notes-dx::%player%} is set:
		set offset of screen group "notes" for player to {notes-dx::%player%} {notes-dy::%player%}

on gui drag end "notes":
	set {notes-dx::%player%} to drag x of "notes" of player
	set {notes-dy::%player%} to drag y of "notes" of player
	set offset of hud "notes_hud" for player to {notes-dx::%player%} {notes-dy::%player%}`,
      en: `command /panel:
	open screen "Notes" to player no dim:
		box at 0 0 size 200x120 color #E60D1322 border #FF38BDF8 radius 6 layer 0 id bg group "notes" draggable design nanovg
		text "&bNotes (drag title bar)" at 0 -48 size 188x14 layer 1 id hdr group "notes" drag_handle design nanovg
		button "Close" at 0 42 size 70x16 layer 2 id btn_close close group "notes" design nanovg
	if {notes-dx::%player%} is set:
		set offset of screen group "notes" for player to {notes-dx::%player%} {notes-dy::%player%}

on gui drag end "notes":
	set {notes-dx::%player%} to drag x of "notes" of player
	set {notes-dy::%player%} to drag y of "notes" of player
	set offset of hud "notes_hud" for player to {notes-dx::%player%} {notes-dy::%player%}`
    },
    since: "1.5.0", related: ["event-gui-drag", "screen-gui-builder", "hud-dynamic", "eff-open-screen"]
  },
  {
    id: "event-gui-drag", category: "events",
    name: { ru: "События перетаскивания GUI (on gui drag)", en: "GUI Drag & Drop Events (on gui drag)" },
    syntax: [
      "on gui drag start [\"<group|element|screen@group>\"]:",
      "on gui drag [\"<group|element|screen@group>\"]:",
      "on gui drag end [\"<group|element|screen@group>\"]:"
    ],
    desc: {
      ru: "Срабатывают, когда игрок начинает, продолжает или завершает перетаскивание элемента или группы с флагом `draggable` на открытом экране (`open screen`). Синонимы: `screen drag start`, `screen drag`, `screen drag end`, `gui drop`.\n• **Плейсхолдеры**: `%group%` (имя группы), `%element%` (id нажатого элемента), `%screen%` (заголовок экрана), `%x%` и `%y%` (верхний левый угол группы в виртуальных пикселях), `%dx%` и `%dy%` (сдвиг текущего жеста), `%offset_x%` и `%offset_y%` (накопленное смещение от базовых координат).\n• **Отмена (`cancel event`)**: поддерживается во всех трёх событиях — при отмене окно/элемент автоматически возвращается на исходную позицию до начала жеста.",
      en: "Fires when a player starts, drags, or drops a `draggable` element or group inside an open custom screen (`open screen`). Aliases: `screen drag start`, `screen drag`, `screen drag end`, `gui drop`.\n• **Placeholders**: `%group%` (group name), `%element%` (clicked element id), `%screen%` (screen title), `%x%` and `%y%` (group top-left in virtual pixels), `%dx%` and `%dy%` (delta of the current drag gesture), `%offset_x%` and `%offset_y%` (cumulative offset from base coordinates).\n• **Cancellation (`cancel event`)**: supported in all three events — cancelling automatically snaps the group/element back to its previous position."
    },
    example: {
      ru: `# Запрещаем утаскивать окно чата слишком высоко (y < 20)
on gui drag end "chat_panel":
	if %y% < 20:
		cancel event
		send action bar "&cСлишком высоко — позиция возвращена" to player
		stop
	set {chat-dx::%player%} to drag x of "chat_panel" of player
	set {chat-dy::%player%} to drag y of "chat_panel" of player
	set offset of hud "chat_hud" for player to {chat-dx::%player%} {chat-dy::%player%}`,
      en: `# Prevent dragging the chat panel too close to the top edge (y < 20)
on gui drag end "chat_panel":
	if %y% < 20:
		cancel event
		send action bar "&cToo high - position reverted" to player
		stop
	set {chat-dx::%player%} to drag x of "chat_panel" of player
	set {chat-dy::%player%} to drag y of "chat_panel" of player
	set offset of hud "chat_hud" for player to {chat-dx::%player%} {chat-dy::%player%}`
    },
    since: "1.5.0", related: ["screen-drag-groups", "event-gui-change", "event-cancellation"]
  },
  {
    id: "studio-themes-scale", category: "commands",
    name: { ru: "Темы, масштаб 20–200%, звуки клавиш и Diff-история Studio", en: "Studio Themes, 20–200% Scale, Keyboard UX & Diff History" },
    syntax: [
      "Studio (F3 + ~) -> Settings (Scale 20%–200%, Themes & Custom RGB, Keyboard Sounds)",
      "Studio (F3 + ~) -> History (Diff ± / Code, vs Prev / vs Current)"
    ],
    desc: {
      ru: "Большое клиентское обновление комфорта работы в **ScriptCraft Studio (v1.5.0)** (все настройки сохраняются локально на клиенте):\n• **Масштаб всей Studio (`20%–200%`, по умолчанию `100%`)**: плавный слайдер и пресеты (`75% / 100% / 125%`) масштабируют всю Студию, текстовый редактор, Проводник, GUI/HUD/3D-редактор, 3D-аниматор, Universal Editor и все модальные окна независимо от настройки GUI Scale в Minecraft.\n• **Темы оформления и свой редактор палитры**: 7 встроенных клиентских тем (**Midnight**, **Emerald**, **Cyber**, **Crimson**, **Amber**, **Arctic**, **Neon Moss**) плюс режим **Своя (Custom)** с RGB-слайдерами для 6 ключевых цветов интерфейса (фон, поверхность, панели, акцент, золото/выделение, текст) — применяются ко всем окнам и редакторам.\n• **Звуки клавиш (`Keyboard UX`)**: встроенный мягкий набор звуков нажатия клавиш, пробела, Enter и Backspace при наборе в Studio; по умолчанию включён и отключается тумблером в Настройках.\n• **Diff-анализ и ползунки в Истории скриптов**: вертикальный и горизонтальный скроллбары, бейдж `+N / -M`, подсветка добавленных строк зелёным (`+`) и удалённых красным (`-`), переключение **`Diff ± / Код`** и сравнение **`vs Пред. / vs Текущ.`**.\n• **Обновлённые контекстные меню ПКМ (v1.5.2)**: все ПКМ-меню Studio (редактор кода, Проводник, Журнал и История) переведены на единую NanoVG-карточку в цветах активной темы с мягкой тенью, верхним бликом, плавной анимацией, векторными иконками, разделителями секций, красной подсветкой удаления и бейджами горячих клавиш справа.",
      en: "Major client-side ergonomics upgrade for **ScriptCraft Studio (v1.5.0–1.5.2)** (all preferences are stored locally per client):\n• **Global Studio Scale (`20%–200%`, default `100%`)**: smooth slider plus quick presets (`75% / 100% / 125%`) scaling the entire Studio, code editor, Explorer, GUI/HUD/3D Builder, 3D Animator, Universal Editor, and all modals independently of Minecraft's GUI Scale.\n• **Client Themes & Custom Palette Editor**: 7 built-in client themes (**Midnight**, **Emerald**, **Cyber**, **Crimson**, **Amber**, **Arctic**, **Neon Moss**) plus a **Custom** theme mode with RGB sliders for 6 palette slots (Background, Surface, Panels, Accent, Gold/Selection, Text) applied across every window and editor.\n• **Keyboard UX Typing Sounds**: soft built-in tactile sounds for keys, Space, Enter, and Backspace while typing in Studio; enabled by default and toggleable in Settings.\n• **Script History Diff Viewer & Scrollbars**: vertical and horizontal draggable scrollbars, `+N / -M` summary badge, green (`+`) added / red (`-`) removed line analysis, **`Diff ± / Code`** toggle, and **`vs Prev / vs Current`** comparison modes.\n• **Redesigned Right-Click Context Menus (v1.5.2)**: every RMB menu in Studio (Code Editor, Explorer, Journal, and Script History) uses a unified theme-synced NanoVG glass card with soft drop shadow, specular highlight, smooth open/hover animations, crisp vector icons, section dividers, crimson danger rows, and right-aligned shortcut badges."
    },
    example: {
      ru: `# Все настройки клиентские — откройте Studio (F3 + ~) -> ⚙ Настройки:
# 1. Масштаб Studio: 20%..200% (под любой монитор, независимо от GUI Scale)
# 2. Звуки клавиш: ВКЛ / ВЫКЛ (мягкие клики при наборе кода)
# 3. Тема оформления: Midnight / Emerald / Cyber / Crimson / Amber / Arctic / Neon Moss / Custom
# 4. Вкладка «История»: включите «Diff ±» чтобы сразу видеть добавленные (+) и удалённые (-) строки`,
      en: `# All preferences are client-side — open Studio (F3 + ~) -> Settings:
# 1. Studio Scale: 20%..200% (fits any monitor independently of Minecraft GUI Scale)
# 2. Keyboard Sounds: ON / OFF (soft tactile feedback while coding)
# 3. Client Theme: Midnight / Emerald / Cyber / Crimson / Amber / Arctic / Neon Moss / Custom
# 4. Script History: switch to "Diff +/-" to inspect added (+) and removed (-) lines immediately`
    },
    since: "1.5.0", related: ["studio-v137-nanovg-ux", "studio-libs-and-colors", "studio-live-linter"]
  },
  {
    id: "expr-geo-collider-parent", category: "nbt",
    name: {
      ru: "NBT исходного блока в geo_collider и выражения parent block / parent location",
      en: "Geo Collider ParentBlock NBT & parent block / parent location Expressions"
    },
    syntax: [
      "nbt \"ParentBlock\" of <loop-block | targeted block | clicked block | block at location>",
      "nbt \"ParentFacing\" of <loop-block | targeted block | clicked block | block at location>",
      "nbt \"ParentX\" / \"ParentY\" / \"ParentZ\" / \"ParentPos\" of <block>",
      "parent block of <loop-block | targeted block | clicked block | block at location>",
      "parent location of <loop-block | targeted block | clicked block | block at location>",
      "<loop-block | event-block | targeted block>'s parent block | parent location"
    ],
    desc: {
      ru: "Когда многоблочный 3D Geo-блок с `hitbox: auto` создаёт вокруг себя невидимые ячейки хитбокса `scriptcraft:geo_collider`, каждая ячейка сохраняет в своём BlockEntity NBT метаданные главного (исходного) блока:\n• **`ParentBlock`** (`String`) — логический ID главного блока (например `\"furniture:izba_stove\"`).\n• **`ParentFacing`** (`String`) — направление главного блока (`north`, `south`, `east`, `west`…).\n• **`ParentPos`** (`{X, Y, Z}`) и плоские **`ParentX`**, **`ParentY`**, **`ParentZ`** (`Int`) — точные координаты исходного блока.\n• Для уже поставленных ранее коллайдеров теги `ParentBlock` и `ParentFacing` подтягиваются автоматически при первом чтении NBT.\n• Для максимально короткого кода доступны выражения **`parent block of <блок>`** (возвращает ID главного блока для коллайдера или ID самого блока для обычных блоков) и **`parent location of <блок>`** (возвращает локацию исходного блока — можно сразу передавать в `play block animation`, `set block`, `teleport` и др.).",
      en: "Whenever a multi-block 3D Geo block with `hitbox: auto` generates invisible `scriptcraft:geo_collider` cells around itself, each collider cell stores its source (parent) block metadata in BlockEntity NBT:\n• **`ParentBlock`** (`String`) — logical ID of the parent block (e.g. `\"furniture:izba_stove\"`).\n• **`ParentFacing`** (`String`) — facing direction of the parent block (`north`, `south`, `east`, `west`...).\n• **`ParentPos`** (`{X, Y, Z}`) plus flat **`ParentX`**, **`ParentY`**, **`ParentZ`** (`Int`) — exact world coordinates of the parent block.\n• For legacy colliders placed in older worlds, `ParentBlock` and `ParentFacing` are lazily resolved from the parent block on first read.\n• For concise scripts, use **`parent block of <block>`** (returns the parent block ID for a collider or the block's own ID otherwise) and **`parent location of <block>`** (returns the parent `ScriptLocation`, ready for `play block animation`, `set block`, `teleport`, etc.)."
    },
    example: {
      ru: `# 1. Чтение исходного блока прямо из NBT гео-коллайдера
command /check_collider:
	set {_parent} to nbt "ParentBlock" of targeted block
	set {_face} to nbt "ParentFacing" of targeted block
	send "&7Исходный блок: &e%{_parent}% &8| &7Направление: &b%{_face}%" to player

# 2. Единая проверка и самого блока, и любых его хитбоксов в радиусе
command /scan_stoves:
	loop blocks in radius 3 of player:
		if parent block of loop-block is "furniture:izba_stove":
			set {_core} to parent location of loop-block
			send "&aНайдена печь, центр в: &f%{_core}%" to player
			stop`,
      en: `# 1. Read the source block directly from geo_collider NBT
command /check_collider:
	set {_parent} to nbt "ParentBlock" of targeted block
	set {_face} to nbt "ParentFacing" of targeted block
	send "&7Parent block: &e%{_parent}% &8| &7Facing: &b%{_face}%" to player

# 2. Match both the main block and any of its auto-hitbox colliders uniformly
command /scan_stoves:
	loop blocks in radius 3 of player:
		if parent block of loop-block is "furniture:izba_stove":
			set {_core} to parent location of loop-block
			send "&aFound stove, core at: &f%{_core}%" to player
			stop`
    },
    since: "1.5.2", related: ["struct-define-block", "expr-item-nbt", "expr-block-properties"]
  },
  {
    id: "studio-schematics-editor", category: "commands",
    name: {
      ru: "Визуальный редактор Схематик в Studio (3D-превью, 3D-камера, создание и вставка .nbt)",
      en: "Visual Schematics Editor in Studio (3D Preview, 3D Free-Cam, Create & Paste .nbt)"
    },
    syntax: [
      "Studio (F3 + ~) → ❖ Editor → Schematics (Builds)",
      "save schematic \"<name>\" from <pos1> to <pos2> [origin <min|player|X Y Z>] [in world \"<world>\"]",
      "paste schematic \"<name>\" at <player|X Y Z> [rotate 0|90|180|270] [mirror none|x|z] [ignore_air] [in world \"<world>\"]"
    ],
    desc: {
      ru: "Раздел **«Схематики (Постройки)»** в **❖ Редакторе Studio** позволяет управлять `.nbt` постройками визуально — без ручного ввода координат и без сторонних модов:\n• **Каталог с сервера**: автоматически загружает список всех файлов из `scriptcraft/schematics/*.nbt` (размеры `W×H×D`, количество непустых блоков, вес в КБ) и объединяет их с командами `save/paste schematic` из открытого скрипта.\n• **Интерактивное 3D-превью**: аппаратный 3D-рендер цветных вокселей с вращением ЛКМ, панорамированием ПКМ, зумом колёсиком и живым отображением выбранных `rotate` (`0/90/180/270°`) и `mirror` (`none/x/z`).\n• **Создание схематики в 3D**: нажмите **«🎥 3D-область»**, чтобы свободной камерой выделить `Pos1` (ЛКМ) и `Pos2` (ПКМ), `Enter/F` — подтвердить (`Esc` — отмена с возвратом в Studio), затем **«💾 Сохранить .nbt»** — постройка мгновенно сохранится на сервер и обновит 3D-превью.\n• **Загрузка и вставка в мир**: нажмите **«🎯 Место в 3D»**, чтобы нацелиться свободной камерой с живым зелёным 3D-контуром габаритов схематики (клавиша **`R`** вращает контур на `90°` прямо в мире!), затем **«⚡ Вставить в мир»** или **«✓ В скрипт»** для вставки готовой команды `paste schematic` / `save schematic` в код.",
      en: "The **Schematics (Builds)** feature inside **Studio ❖ Editor** lets you browse, preview, capture, and paste `.nbt` structures visually without typing coordinates or installing extra tools:\n• **Live Server Catalog**: automatically lists every `scriptcraft/schematics/*.nbt` file on the server (dimensions `W×H×D`, non-air block count, KB size) alongside `save/paste schematic` lines in the active script.\n• **Interactive 3D Voxel Preview**: hardware depth-tested shaded 3D voxel preview with LMB orbit, RMB pan, scroll zoom, and real-time `rotate` (`0/90/180/270°`) and `mirror` (`none/x/z`) preview.\n• **3D Free-Cam Area Capture**: click **“🎥 3D Area”** to fly freely and pick `Pos1` (LMB) and `Pos2` (RMB), press `Enter/F` to confirm (`Esc` cancels and returns cleanly to Studio), then click **“💾 Save .nbt”** to save immediately and refresh the 3D preview.\n• **3D Placement & Instant Paste**: click **“🎯 3D Spot”** to pick a target position with a live green 3D bounding box of the schematic (press **`R`** to rotate by `90°` in-world!), then click **“⚡ Paste in World”** or **“✓ To Script”** to insert the generated `paste schematic` / `save schematic` line."
    },
    example: {
      ru: `# Пример скрипта, сгенерированного через Studio → ❖ Редактор → Схематики:
command /spawn_gate:
	if schematic "castle_gate" exists:
		paste schematic "castle_gate" at player rotate 90 ignore_air
		send "&aВорота вставлены!" to player
	else:
		send "&cСначала сохраните схематику castle_gate в ❖ Редакторе Studio!" to player`,
      en: `# Script generated via Studio -> ❖ Editor -> Schematics:
command /spawn_gate:
	if schematic "castle_gate" exists:
		paste schematic "castle_gate" at player rotate 90 ignore_air
		send "&aGate pasted!" to player
	else:
		send "&cSave schematic castle_gate in Studio ❖ Editor first!" to player`
    },
    since: "1.5.2", related: ["eff-fill-schematics", "studio-universal-editor", "struct-define-region", "cond-v126-checks"]
  },
  {
    id: "cfg-resourceCacheMode", category: "config",
    name: {
      ru: "Защита клиентского кэша ресурсов (resourceCacheMode: encrypted / memory / plain)",
      en: "Client Resource Cache Protection (resourceCacheMode: encrypted / memory / plain)"
    },
    syntax: [
      "[resources]\n\tresourceCacheMode = \"encrypted\" | \"memory\" | \"plain\""
    ],
    desc: {
      ru: "Индивидуальная серверная настройка в `scriptcraft/config.toml` (передаётся клиентам автоматически при входе), определяющая, как клиент хранит скачанные с сервера текстуры, модели `.geo.json`, анимации, звуки `.ogg` и шрифты `.ttf`/`.otf`:\n• **`\"encrypted\"` (по умолчанию)** — защищённое хранилище **AES-256-GCM**: файлы сохраняются в `scriptcraft/cache/servers/<ip>/vault/<hmac>.scv` с обезличенными HMAC-SHA256 именами (без папок и расширений) и шифрованным индексом `.idx.scv`. Уникальный 256-битный ключ генерируется и хранится **только на сервере** (`scriptcraft/.vault.key`), передаётся клиенту в оперативную память на время сессии и зануляется при выходе. Расшифровка происходит на лету в RAM внутри ресурспака, GeckoLib, NanoVG и рендереров — на диск в открытом виде ничего не распаковывается даже во время игры! Если у игрока уже были скачаны те же файлы до v1.5.3, клиент сам зашифрует их локально (0 байт по сети) и удалит открытые копии.\n• **`\"memory\"`** — строгий режим только в оперативной памяти: на диск клиента не записывается ни одного файла (старый кэш этого сервера очищается), при выходе память очищается, при следующем входе ресурсы скачиваются заново.\n• **`\"plain\"`** — классические открытые файлы в `scriptcraft/cache/servers/<ip>/assets/` (удобно для отладки или открытых ресурспаков).\n• Для ротации ключа достаточно удалить `scriptcraft/.vault.key` на сервере и перезапустить сервер.",
      en: "Per-server setting in `scriptcraft/config.toml` (pushed automatically to clients on join) controlling how clients store synced server textures, `.geo.json` models, animations, `.ogg` sounds, and `.ttf`/`.otf` fonts:\n• **`\"encrypted\"` (default)** — **AES-256-GCM** encrypted vault: files are saved under `scriptcraft/cache/servers/<ip>/vault/<hmac>.scv` with HMAC-SHA256 obfuscated filenames (no subdirectories or extensions) and an encrypted `.idx.scv` index. A unique 256-bit key is generated and stored **only on the server** (`scriptcraft/.vault.key`), sent to client RAM for the active session, and zeroed out on disconnect. Decryption happens on the fly in RAM inside `GeneratedAssetsPack`, GeckoLib, NanoVG, and all client renderers — plaintext files are never unpacked to disk, even while playing! Existing plain files cached before v1.5.3 are automatically migrated and encrypted locally (0 bytes re-downloaded) and their plain copies deleted.\n• **`\"memory\"`** — strict RAM-only mode: zero files are written to client disk (any previous disk cache for that server is purged), cleared on disconnect, and re-downloaded on next join.\n• **`\"plain\"`** — classic open folder cache in `scriptcraft/cache/servers/<ip>/assets/` (useful for debugging or open packs).\n• To rotate the server key, delete `scriptcraft/.vault.key` on the server and restart."
    },
    example: {
      ru: `# scriptcraft/config.toml (на сервере):
[resources]
	syncResourcesToClients = true
	disableVanillaResourcePackPrompt = true
	# "encrypted" (по умолчанию) | "memory" | "plain"
	resourceCacheMode = "encrypted"
	maxResourceSizeMb = 256
	resourceChunkSizeKb = 256`,
      en: `# scriptcraft/config.toml (on the server):
[resources]
	syncResourcesToClients = true
	disableVanillaResourcePackPrompt = true
	# "encrypted" (default) | "memory" | "plain"
	resourceCacheMode = "encrypted"
	maxResourceSizeMb = 256
	resourceChunkSizeKb = 256`
    },
    since: "1.5.3", related: ["cfg-resources-cache", "cfg-syncResourcesToClients", "cfg-maxResourceSizeMb", "res-auto-ogg-studio"]
  },
  {
    id: "eff-spotlight", category: "effects",
    name: {
      ru: "Динамические прожекторы, фонарики и фары (spawn / attach spotlight)",
      en: "Dynamic Spotlights, Flashlights & Headlights (spawn / attach spotlight)"
    },
    syntax: [
      "spawn|create spotlight \"<id>\" at <x y z | location> [facing <yaw> [pitch] | yaw <Y> pitch <P> | towards <loc>] [color <#HEX>] [range <N>] [angle <deg>] [intensity <N>] [spin <deg/s>] [flicker <0..1>] [beam [alpha <A>] | no beam] [for <target>]",
      "attach spotlight \"<id>\" to <player | entity | npc \"id\"> [mode look|body|left_hand] [offset <dx dy dz>] [color <#HEX>] [range <N>] [angle <deg>] [intensity <N>] [flicker <0..1>] [beam [alpha <A>] | no beam] [for <target>]",
      "set spotlight \"<id>\" color|range|angle|intensity|facing|yaw|pitch|spin|flicker|beam|beam_alpha to <value>",
      "move spotlight \"<id>\" to <x y z | location>",
      "remove spotlight \"<id>\"   |   clear spotlights",
      "if spotlight \"<id>\" exists   |   %spotlights%   |   %spotlight count%"
    ],
    desc: {
      ru: "Создаёт настоящие **направленные конусы динамического света** — тактические фонарики в руке, прожекторы охраны с вращением, полицейские маяки и фары транспорта. Работает **на ванильном Forge 1.20.1 без шейдеров, OptiFine и Embeddium**:\n• **Окклюзия стен (3D DDA)**: свет и объёмный луч обрезаются стенами и блоками — фонарик не просвечивает сквозь закрытые двери и стены.\n• **Режимы привязки**: `mode look` следует за взглядом игрока/сущности с 144Hz интерполяцией (плавно без дёрганий), `mode left_hand` смещает источник в левую руку, `mode body` привязывается к направлению корпуса машины/моба (идеально для фар!).\n• **Объёмный 3D-луч (`beam`)**: мягкий полупрозрачный световой конус в воздухе (можно настроить прозрачность `beam alpha 0.14` или отключить `no beam`).\n• **Эффекты**: непрерывное вращение `spin <град/сек>` для охранных прожекторов и маяков, случайное мерцание `flicker <0..1>` для старых ламп, плюс динамическая подсветка 3D-мобов и GeckoLib-моделей.\n• **Видимость**: по умолчанию виден всем игрокам в измерении; с `for <игрок>` — только выбранной цели. При выходе игрока или смерти сущности привязанный прожектор автоматически удаляется.",
      en: "Creates real **directional dynamic light cones** — handheld flashlights, rotating guard searchlights, beacons, and vehicle headlights. Works on **vanilla Forge 1.20.1 without shaders, OptiFine, or Embeddium**:\n• **Wall Occlusion (3D DDA)**: both the projected light cone and volumetric beam clip against solid blocks and walls so flashlights never bleed through closed doors.\n• **Attachment Modes**: `mode look` tracks the player's or entity's camera smoothly at frame rate, `mode left_hand` offsets to the offhand, and `mode body` locks to the entity/vehicle body yaw (ideal for car headlights!).\n• **Volumetric 3D Beam (`beam`)**: soft translucent light cone in mid-air (customize opacity with `beam alpha 0.14` or disable via `no beam`).\n• **Effects**: continuous rotation (`spin <deg/s>`) for searchlights, random flicker (`flicker <0..1>`) for failing lamps, and dynamic illumination of 3D entities and GeckoLib models.\n• **Visibility**: visible to everyone in the dimension by default, or scoped with `for <target>`. Attached spotlights auto-cleanup when the host entity dies or disconnects."
    },
    example: {
      ru: `# 1. Тактический фонарик в руке игрока (вкл/выкл по ПКМ)
on right click with "minecraft:spyglass":
	if spotlight "fl_%player%" exists:
		remove spotlight "fl_%player%"
		send actionbar "&7Фонарик выключен" to player
	else:
		attach spotlight "fl_%player%" to player color #FFF4D6 range 24 angle 34 intensity 1.3 beam alpha 0.12
		send actionbar "&eФонарик включён" to player

# 2. Вращающийся прожектор охраны с тревогой
command /searchlight:
	spawn spotlight "tower_beam" at location of player ~~ vector(0, 4, 0) facing 0 32 color #38BDF8 range 32 angle 26 intensity 1.4 spin 38 beam`,
      en: `# 1. Handheld tactical flashlight toggled on right click
on right click with "minecraft:spyglass":
	if spotlight "fl_%player%" exists:
		remove spotlight "fl_%player%"
		send actionbar "&7Flashlight OFF" to player
	else:
		attach spotlight "fl_%player%" to player color #FFF4D6 range 24 angle 34 intensity 1.3 beam alpha 0.12
		send actionbar "&eFlashlight ON" to player

# 2. Rotating guard tower searchlight
command /searchlight:
	spawn spotlight "tower_beam" at location of player ~~ vector(0, 4, 0) facing 0 32 color #38BDF8 range 32 angle 26 intensity 1.4 spin 38 beam`
    },
    since: "1.5.3", related: ["eff-colored-light", "define-entity", "eff-decal"]
  },
  {
    id: "eff-decal", category: "effects",
    name: {
      ru: "Декали и наклейки на поверхностях (place decal)",
      en: "World Surface Decals (place decal)"
    },
    syntax: [
      "place|spawn decal [\"<id>\"] texture \"<ns:path.png>\" at <x y z | location> [face up|down|north|south|east|west] [size <W> | <W>x<H>] [rotation <deg>] [color <#HEX>] [alpha <0..1>] [emissive] [ttl|duration <time>] [persistent] [for <target>]",
      "remove decal \"<id>\"   |   remove decals in radius <R> of <location | target>   |   clear decals",
      "if decal \"<id>\" exists   |   %decals%   |   %decal count%"
    ],
    desc: {
      ru: "Наклеивает плоскую прозрачную PNG-текстуру прямо на любую грань блока в мире **без замены блоков и без спавна сущностей** — идеально для следов пуль, крови, граффити, плакатов, дорожной разметки, трещин и табличек:\n• **Совместимость с защитой кэша**: текстуры загружаются напрямую из `ClientResourceVault` (включая зашифрованный режим `encrypted` и `memory`), из `scriptcraft/resources/assets/...` и из ванильных ресурспаков.\n• **Геометрия и стиль**: любая грань `face up|down|north|south|east|west`, произвольный размер `size 1.5` или `size 2.5x1.2`, поворот `rotation <градусы>`, цветовой тинт `color #HEX`, прозрачность `alpha 0..1` и свечение в темноте `emissive` (без `emissive` декаль принимает реальное освещение мира и цветной RGB-свет!).\n• **Время жизни и сохранение**: `ttl 30s` / `duration 30s` автоматически и плавно растворяет декаль за последнюю секунду (удобно для следов выстрелов); `persistent` сохраняет декаль в `scriptcraft/decals.json` между перезапусками сервера.\n• **Очистка**: `remove decal \"<id>\"`, `remove decals in radius <R> of <центр>` или `clear decals`.",
      en: "Projects a flat transparent PNG texture directly onto any block face **without replacing blocks or spawning entities** — ideal for bullet holes, blood splatters, graffiti, posters, road markings, cracks, and warning signs:\n• **Vault Compatible**: loads textures directly from `ClientResourceVault` (including `encrypted` and `memory` modes), local `scriptcraft/resources/assets/...`, and vanilla resource packs.\n• **Geometry & Styling**: any block face (`up|down|north|south|east|west`), custom `size 1.5` or `size 2.5x1.2`, `rotation <deg>`, tint `color #HEX`, opacity `alpha 0..1`, and `emissive` fullbright glow (without `emissive`, decals receive real world light plus RGB colored lights!).\n• **Lifetime & Persistence**: `ttl 30s` / `duration 30s` smoothly fades the decal out during its final second (great for bullet holes); `persistent` saves it to `scriptcraft/decals.json` across restarts.\n• **Cleanup**: `remove decal \"<id>\"`, `remove decals in radius <R> of <center>`, or `clear decals`."
    },
    example: {
      ru: `# 1. Постоянный плакат на северной стене (сохраняется после рестарта)
command /poster:
	place decal "poster_1" texture "myrp:textures/decals/warning_poster.png" at location of targeted block face north size 1.6x2.2 persistent

# 2. Временный след от выстрела с плавным исчезновением через 20 секунд
on right click with "minecraft:iron_horse_armor":
	raycast from eye of player distance 32
	if raycast hit block:
		place decal texture "myrp:textures/decals/bullet_hole.png" at %ray_location% face up size 0.35 rotation (random integer between 0 and 360) ttl 20s`,
      en: `# 1. Persistent warning poster on a north-facing wall
command /poster:
	place decal "poster_1" texture "myrp:textures/decals/warning_poster.png" at location of targeted block face north size 1.6x2.2 persistent

# 2. Temporary bullet hole that fades out after 20 seconds
on right click with "minecraft:iron_horse_armor":
	raycast from eye of player distance 32
	if raycast hit block:
		place decal texture "myrp:textures/decals/bullet_hole.png" at %ray_location% face up size 0.35 rotation (random integer between 0 and 360) ttl 20s`
    },
    since: "1.5.3", related: ["eff-spotlight", "cfg-resourceCacheMode", "eff-raycast"]
  },
  {
    id: "struct-define-ai-patrol", category: "structures",
    name: {
      ru: "Система ИИ и маршрутов патрулирования для NPC и мобов (define patrol & define ai)",
      en: "AI Profiles & Patrol Routes for NPCs and Mobs (define patrol & define ai)"
    },
    syntax: [
      "define patrol \"<id>\":\n\tworld: \"minecraft:overworld\"\n\tmode: loop | pingpong | once\n\tspeed: <0.1..3.0>\n\tpoint: <X Y Z> [wait <time>] [look <yaw> [pitch]]",
      "define ai \"<id>\":\n\tpatrol: \"<patrol_id>\"\n\tvision_range: <N>   |   vision_fov: <10..360>   |   hearing_range: <N>\n\ttarget: players | mobs | hostile | all | none\n\tignore_creative: true | false   |   ignore_permission: \"<node>\"\n\tbehavior: attack | chase | flee | investigate | observe\n\tpatrol_speed: <N>   |   chase_speed: <N>\n\tattack_range: <N>   |   attack_damage: <N>   |   attack_cooldown: <20t|1s>\n\tlose_time: <5s>   |   investigate_time: <4s>\n\topen_doors: true | false   |   return_home: true | false\n\tidle_anim / walk_anim / chase_anim / attack_anim / investigate_anim / flee_anim: \"<anim>\"",
      "set ai of <entity | npc \"id\"> to \"<ai_id>\"   |   apply ai \"<ai_id>\" to <entity | npc \"id\">",
      "set patrol of <entity | npc \"id\"> to \"<patrol_id>\"   |   clear ai of <entity | npc \"id\">",
      "set ai state of <entity | npc \"id\"> to idle|patrol|investigate|chase|attack|flee|return",
      "set ai target of <entity | npc \"id\"> to <target | none>   |   make <entity | npc \"id\"> investigate <loc>",
      "notify ai sound at <loc | player> [radius <R>]   |   add patrol point <X Y Z | loc> [wait <time>] [look <yaw> <pitch>] to \"<patrol_id>\"   |   clear patrol \"<patrol_id>\"",
      "if <entity | npc \"id\"> can [not] see <target>   |   if <entity | npc \"id\"> has [no] ai",
      "ai state of <entity>   |   ai patrol of <entity>   |   ai target of <entity>   |   ai waypoint of <entity>"
    ],
    desc: {
      ru: "Единая декларативная система **умного ИИ и патрулирования**, работающая **одинаково и для фейковых игроков-NPC (`spawn npc`), и для 3D Geo-мобов (`define entity`) и любых ванильных мобов**:\n• **Конечный автомат состояний (FSM)**: `idle` → `patrol` → `investigate` → `chase` → `attack` / `flee` → `return`. При потере цели из виду ИИ сначала осматривает последнюю известную позицию (`investigate`), а затем возвращается на маршрут (`return_home: true`).\n• **Конус зрения и проверка стен**: сущность видит цель только в пределах `vision_range` и угла обзора `vision_fov°` с реальным 3D-рейкастом препятствий (`can see`). Игроков с правом `ignore_permission` (например `role.guard`) или в креативе (`ignore_creative: true`) охрана игнорирует.\n• **Реакция на шум (`hearing_range`)**: команда `notify ai sound at <точка> radius <R>` оповещает всех NPC и мобов с ИИ в радиусе — они прерывают патруль, переходят в `investigate` и идут проверять источник шума!\n• **Умные двери**: при `open_doors: true` NPC и мобы сами открывают деревянные двери и калитки на пути и закрывают их за собой.\n• **Анимации состояний**: `idle_anim`, `walk_anim`, `chase_anim`, `attack_anim`, `investigate_anim`, `flee_anim` автоматически запускают PlayerAnimator-эмоции на NPC или GeckoLib-клипы на 3D-мобах при смене состояния.\n• **Визуальные редакторы в Studio**: в **❖ Редакторе** доступны **«Патрули (Маршруты)»** (2D-карта + кнопка **«📍 3D-камера маршрута»**, где точки ставятся ЛКМ в мире, `Shift+ЛКМ` ставит пост с паузой и взглядом, `ПКМ` удаляет, `R` меняет режим) и **«Профили ИИ»** (живой радар конуса зрения, слуха и дистанции атаки).",
      en: "A unified declarative **smart AI and patrol system** that works identically on **Fake Player NPCs (`spawn npc`), 3D Geo mobs (`define entity`), and vanilla mobs**:\n• **Finite State Machine (FSM)**: `idle` -> `patrol` -> `investigate` -> `chase` -> `attack` / `flee` -> `return`. When losing sight of a target, the AI inspects the last known position (`investigate`) before returning to its route (`return_home: true`).\n• **FOV Vision Cone & Line-of-Sight**: entities only spot targets within `vision_range` and `vision_fov` degrees with true 3D collider raycasts (`can see`). Players with `ignore_permission` (e.g. `role.guard`) or in creative/spectator (`ignore_creative: true`) are ignored.\n• **Sound & Noise Alerts (`hearing_range`)**: `notify ai sound at <loc> radius <R>` alerts all nearby AI NPCs and mobs so they pause patrolling and investigate the noise!\n• **Automatic Doors**: with `open_doors: true`, patrolling NPCs and mobs automatically open wooden doors and fence gates along their path and close them behind themselves.\n• **State Animations**: `idle_anim`, `walk_anim`, `chase_anim`, `attack_anim`, `investigate_anim`, and `flee_anim` automatically switch PlayerAnimator emotes on NPCs or GeckoLib clips on 3D mobs.\n• **Visual Studio Editors**: open **Studio ❖ Editor** for **Patrols (Routes)** (2D map + **“📍 3D Path Picker”** free-cam where LMB adds waypoints, `Shift+LMB` adds a lookout post with wait/look, RMB removes, `R` cycles mode) and **AI Profiles** (live vision-cone, hearing, and attack radar)."
    },
    example: {
      ru: `define patrol "hallway_guard":
	world: "minecraft:overworld"
	mode: pingpong
	speed: 0.9
	point: 10.5 64 5.5 wait 3s look 90 0
	point: 24.5 64 5.5 wait 2s look -90 0

define ai "scp_guard":
	patrol: "hallway_guard"
	vision_range: 18
	vision_fov: 110
	hearing_range: 14
	target: players
	ignore_permission: "role.guard"
	behavior: attack
	patrol_speed: 0.85
	chase_speed: 1.25
	attack_damage: 5.0
	open_doors: true
	idle_anim: "scriptcraft:guard_idle"
	walk_anim: "scriptcraft:guard_walk"
	chase_anim: "scriptcraft:guard_run"

command /spawn_guard:
	spawn npc "guard_1" at player named "&9Охранник" skin "Steve" vulnerable
	set ai of npc "guard_1" to "scp_guard"

# При выстреле или взрыве — поднимаем тревогу у ближайших охранников
on right click with "minecraft:crossbow":
	notify ai sound at player radius 20`,
      en: `define patrol "hallway_guard":
	world: "minecraft:overworld"
	mode: pingpong
	speed: 0.9
	point: 10.5 64 5.5 wait 3s look 90 0
	point: 24.5 64 5.5 wait 2s look -90 0

define ai "scp_guard":
	patrol: "hallway_guard"
	vision_range: 18
	vision_fov: 110
	hearing_range: 14
	target: players
	ignore_permission: "role.guard"
	behavior: attack
	patrol_speed: 0.85
	chase_speed: 1.25
	attack_damage: 5.0
	open_doors: true
	idle_anim: "scriptcraft:guard_idle"
	walk_anim: "scriptcraft:guard_walk"
	chase_anim: "scriptcraft:guard_run"

command /spawn_guard:
	spawn npc "guard_1" at player named "&9Security Guard" skin "Steve" vulnerable
	set ai of npc "guard_1" to "scp_guard"

# Alert nearby guards when firing a weapon
on right click with "minecraft:crossbow":
	notify ai sound at player radius 20`
    },
    since: "1.5.3", related: ["event-ai-patrol", "eff-npc", "define-entity", "struct-define-region"]
  },
  {
    id: "event-ai-patrol", category: "events",
    name: {
      ru: "События ИИ и патрулирования (on ai / npc / mob ...)",
      en: "AI & Patrol Events (on ai / npc / mob ...)"
    },
    syntax: [
      "on ai|npc|mob spot target [of \"<ai_id>\"]:",
      "on ai|npc|mob lose target [of \"<ai_id>\"]:",
      "on ai|npc|mob reach waypoint [of \"<patrol_id>\"]:",
      "on ai|npc|mob state change [of \"<ai_id>\"]:",
      "on ai|npc|mob hear sound [of \"<ai_id>\"]:"
    ],
    desc: {
      ru: "Срабатывают при ключевых переходах конечного автомата ИИ у NPC и мобов (`define ai` / `define patrol`). Префиксы `ai`, `npc` и `mob` взаимозаменяемы.\n• **`on ai spot target`**: сущность впервые заметила цель в конусе зрения (`event-entity`, `%entity%`, `%target%`, `%ai%`, `%state%`).\n• **`on ai lose target`**: сущность потеряла цель по истечении `lose_time` (`event-entity`, `%target%`, `%ai%`).\n• **`on ai reach waypoint`**: достигнута очередная точка маршрута (`event-entity`, `%patrol%`, `%waypoint%`, `%x%`, `%y%`, `%z%`).\n• **`on ai state change`**: любая смена состояния FSM (`%state%`, `%old_state%`, `%ai%`).\n• **`on ai hear sound`**: ИИ услышал шум от `notify ai sound` (`%x%`, `%y%`, `%z%`, `%radius%`, `%ai%`).",
      en: "Triggered on key AI finite-state-machine transitions for both NPCs and mobs (`define ai` / `define patrol`). The `ai`, `npc`, and `mob` prefixes are interchangeable.\n• **`on ai spot target`**: entity spots a target inside its vision cone (`event-entity`, `%entity%`, `%target%`, `%ai%`, `%state%`).\n• **`on ai lose target`**: entity loses track of its target after `lose_time` (`event-entity`, `%target%`, `%ai%`).\n• **`on ai reach waypoint`**: entity arrives at a patrol waypoint (`event-entity`, `%patrol%`, `%waypoint%`, `%x%`, `%y%`, `%z%`).\n• **`on ai state change`**: any FSM state transition (`%state%`, `%old_state%`, `%ai%`).\n• **`on ai hear sound`**: entity hears a sound from `notify ai sound` (`%x%`, `%y%`, `%z%`, `%radius%`, `%ai%`)."
    },
    example: {
      ru: `on ai spot target of "scp_guard":
	broadcast "&c[Охрана] &fОбнаружен нарушитель: &e%target%!"
	play sound minecraft:block.note_block.bell at event-entity with volume 1.2 pitch 1.6

on ai hear sound of "scp_guard":
	send actionbar "&eОхранник услышал шум и идёт проверять..." to all players

on ai reach waypoint of "hallway_guard":
	log "Guard reached point #%waypoint% (%x%, %y%, %z%)"`,
      en: `on ai spot target of "scp_guard":
	broadcast "&c[Security] &fIntruder spotted: &e%target%!"
	play sound minecraft:block.note_block.bell at event-entity with volume 1.2 pitch 1.6

on ai hear sound of "scp_guard":
	send actionbar "&eA guard heard a noise and is investigating..." to all players

on ai reach waypoint of "hallway_guard":
	log "Guard reached point #%waypoint% (%x%, %y%, %z%)"`
    },
    since: "1.5.3", related: ["struct-define-ai-patrol", "event-npc", "eff-npc"]
  },
  {
    id: "screen-vanilla-overlay", category: "screen",
    name: {
      ru: "Интерактивные оверлеи поверх ванильных меню и 1:1 превью в Studio (overlay screen)",
      en: "Interactive Vanilla Menu Overlays & 1:1 Studio Previews (overlay screen)"
    },
    syntax: [
      "overlay screen \"<id>\" on vanilla <menu> [for <target>]:",
      "attach screen \"<id>\" to vanilla <menu> [for <target>]:",
      "remove overlay \"<id>\" [on vanilla <menu>] [for <target>]",
      "clear vanilla overlays [of <menu>] [for <target>]",
      "on open <inventory|creative_inventory|pause|options|controls|video|sound|language|resource_packs|skin_customization|chat_settings|accessibility|mouse_settings|lan|chest|crafting|furnace|anvil|enchanting|villager|chat|tab|death|advancements|stats|social|book|sign|sleep|any>:",
      "on close <menu>:",
      "%vanilla menu%   |   vanilla menu of <player>"
    ],
    desc: {
      ru: "Позволяет **добавлять собственные кликабельные панели, кнопки, списки, поля ввода, ползунки, полосы и 3D-элементы прямо поверх живых ванильных экранов** (инвентаря `E`, ESC-паузы, настроек, сундука, верстака, печки, наковальни, чата и др.) **НЕ отменяя и не ломая само ванильное меню**:\n• **`overlay screen` vs `attach screen`**: `overlay screen` привязывает интерактивный оверлей (обычно вызывается в `on open inventory:` без `cancel event`, чтобы каждый раз обновлять живые данные); `attach screen` сразу помечает оверлей постоянным (`persistent`), поэтому его достаточно вызвать 1 раз в `on join:` и он будет автоматически появляться при каждом открытии указанного ванильного меню!\n• **Полная интерактивность**: клики по элементам оверлея перехватываются до ванильного экрана (слоты инвентаря за пределами оверлея работают штатно), поддерживаются кнопки (`run`, `fn:`, `vanilla:...`), поля ввода `input`, ползунки `slider`, переключатели `toggle`, прокрутка списков `list` колёсиком, подсказки `tooltip` и живое автообновление переменных и атрибутов.\n• **События `on open` и `on close` для всех меню**: теперь работают для всех ванильных экранов включая `options`, `controls`, `video`, `sound`, `language`, `resource_packs`, `skin_customization`, `chat_settings`, `accessibility`, `mouse_settings`, `lan`, `creative_inventory`, `furnace`, `anvil`, `enchanting`, `chest`, `crafting`, `villager`, `inventory`, `pause`, `chat`, `tab`, `death`, `advancements`, `stats`, `social`, `book`, `sign`, `sleep` и `any`.\n• **1:1 Превью ванильных меню в GUI-редакторе Studio**: при привязке экрана к любому ванильному меню на холсте редактора отображается точный макет 1:1 (например `176×166` ванильного инвентаря со всеми слотами брони, крафта 2×2 и 27+9 слотами), переключатель режима **«⇄ Замена меню / ＋ Оверлей поверх»**, кнопка скрытия ванильного фона и готовый шаблон боковой панели инвентаря!",
      en: "Lets you **attach interactive custom panels, buttons, lists, text inputs, sliders, bars, and 3D widgets directly on top of live vanilla screens** (inventory `E`, pause/ESC, options, chest, crafting, furnace, anvil, chat, etc.) **without cancelling or replacing the vanilla screen itself**:\n• **`overlay screen` vs `attach screen`**: `overlay screen` installs an overlay (typically inside `on open inventory:` without `cancel event` to refresh live values each time); `attach screen` marks it persistent so calling it once in `on join:` automatically displays the overlay every time that vanilla menu opens!\n• **Full Interactivity**: clicks inside overlay widgets are handled cleanly while all vanilla inventory slots and buttons outside the overlay continue working normally — supports `button`, `input`, `slider`, `toggle`, scrollable `list`, tooltips, and real-time variable/attribute refresh.\n• **`on open` & `on close` for All Menus**: expanded to cover every vanilla menu including `options`, `controls`, `video`, `sound`, `language`, `resource_packs`, `skin_customization`, `chat_settings`, `accessibility`, `mouse_settings`, `lan`, `creative_inventory`, `furnace`, `anvil`, `enchanting`, `chest`, `crafting`, `villager`, `inventory`, `pause`, `chat`, `tab`, `death`, `advancements`, `stats`, `social`, `book`, `sign`, `sleep`, and `any`.\n• **1:1 Live Vanilla Menu Previews in Studio GUI Editor**: when bound to any vanilla menu, the GUI editor renders an exact 1:1 reference backdrop (such as the `176×166` vanilla inventory with armor, 2×2 crafting, and 27+9 slots), a **“⇄ Replace Menu / ＋ Overlay on Top”** mode toggle, a backdrop visibility toggle, and ready-made side-panel presets!"
    },
    example: {
      ru: `# Добавляем кликабельную боковую панель прямо справа от ванильного инвентаря (E)
on join:
	attach screen "inv_sidebar" to vanilla inventory for player:
		box at 136 0 size 88x166 anchor center color #E80D1524 gradient #E8162238 border #FF38BDF8 radius 7 shadow layer 0 design nanovg
		text "&#38BDF8&l✦ МЕНЮ" at 136 -68 anchor center shadow layer 2
		button "🎒 Рюкзак" at 136 -40 size 74x20 anchor center run "backpack" layer 2 design nanovg
		button "🔨 Крафты" at 136 -14 size 74x20 anchor center run "crafts" layer 2 design nanovg
		button "⚙ Настройки" at 136 12 size 74x20 anchor center run "vanilla:options" layer 2 design nanovg

# Реакция на открытие и закрытие любого ванильного меню
on open options:
	send actionbar "&7Открыты настройки (&f%menu%&7)" to player

on close inventory:
	send actionbar "&7Инвентарь закрыт" to player`,
      en: `# Attach a clickable side panel right beside the live 176x166 vanilla inventory (E)
on join:
	attach screen "inv_sidebar" to vanilla inventory for player:
		box at 136 0 size 88x166 anchor center color #E80D1524 gradient #E8162238 border #FF38BDF8 radius 7 shadow layer 0 design nanovg
		text "&#38BDF8&l✦ MENU" at 136 -68 anchor center shadow layer 2
		button "Backpack" at 136 -40 size 74x20 anchor center run "backpack" layer 2 design nanovg
		button "Recipes" at 136 -14 size 74x20 anchor center run "crafts" layer 2 design nanovg
		button "Options" at 136 12 size 74x20 anchor center run "vanilla:options" layer 2 design nanovg

# React when opening or closing any vanilla menu
on open options:
	send actionbar "&7Opened menu: &f%menu%" to player

on close inventory:
	send actionbar "&7Inventory closed" to player`
    },
    since: "1.5.3", related: ["vanilla-ui-replace", "event-open", "screen-gui-builder", "vanilla-ui-hud-v140"]
  },
  {
    id: "eff-rotation-body", category: "effects",
    name: {
      ru: "Поворот взгляда и тела (set yaw/pitch/body yaw, align/lock body)",
      en: "Look & Body Rotation (set yaw/pitch/body yaw, align/lock body)"
    },
    syntax: [
      "set pitch of <entity> to <number>   |   set <entity>'s pitch to <number>",
      "set yaw of <entity> to <number> [keep_body]   |   set <entity>'s yaw to <number> [keep_body]",
      "set body yaw of <entity> to <number>   |   set head yaw of <entity> to <number>",
      "set rotation of <entity> to yaw <Y> pitch <P> [keep_body]",
      "set rotation of <entity> to <Y> <P> [keep_body]",
      "align body of <entity> [to <yaw>]   |   sync body of <entity>",
      "lock body of <entity> [to <yaw>]   |   unlock body of <entity>",
      "yaw of <entity>  |  pitch of <entity>  |  body yaw of <entity>  |  head yaw of <entity>"
    ],
    desc: {
      ru: "Полный контроль над углами поворота игроков и любых сущностей с решением проблемы ванильного перекрута торса (`yBodyRot`):\n• **Установка `pitch` и `yaw`**: `set pitch of player to 90` и `set yaw of player to 180` работают для игроков (через относительный пакет телепортации без дёргания позиции) и для всех мобов/NPC/сущностей; `set rotation of player to yaw 180 pitch 15` меняет оба угла одновременно.\n• **Глобальное выравнивание тела при телепорте и анимациях**: при `teleport ... to <локация>`, `set yaw`, `set rotation` и старте `play animation` сервер отправляет клиентам пакет `BodyRotationPacket`, который мгновенно выравнивает `yBodyRot` и `yHeadRot` без 1-секундного перекрута торса (добавьте `keep_body`, если нужно ванильное поведение).\n• **Отдельный поворот торса/головы и фиксация тела**: `set body yaw` и `set head yaw` крутят торс и голову раздельно; `align body of player [to <yaw>]` разово выравнивает тело; `lock body of player` жёстко синхронизирует торс со взглядом (или фиксирует на конкретном `to <yaw>` — идеально для катсцен, анимаций, кресел и постов), а `unlock body of player` возвращает обычное поведение.\n• **Выражения**: `yaw of <цель>`, `pitch of <цель>`, `body yaw of <цель>` и `head yaw of <цель>` (включая притяжательные `player's body yaw`).",
      en: "Complete rotation control for players and entities while solving Minecraft's vanilla torso twist (`yBodyRot`):\n• **Setting `pitch` & `yaw`**: `set pitch of player to 90` and `set yaw of player to 180` work seamlessly on players (via relative-position teleport flags with zero position jitter) and all mobs/NPCs/entities; `set rotation of player to yaw 180 pitch 15` updates both angles atomically.\n• **Global Body Alignment on Teleport & Animations**: `teleport ... to <loc>`, `set yaw`, `set rotation`, and `play animation` automatically send `BodyRotationPacket` to all tracking clients so `yBodyRot` and `yHeadRot` snap cleanly without vanilla torso twisting (append `keep_body` to opt out).\n• **Independent Body/Head Yaw & Body Lock**: `set body yaw` and `set head yaw` rotate torso and head independently; `align body of player [to <yaw>]` snaps body alignment once; `lock body of player` continuously tracks look yaw (or locks torso to a fixed `to <yaw>` — ideal for emotes, cutscenes, and seats), while `unlock body of player` restores vanilla behavior.\n• **Expressions**: `yaw of <target>`, `pitch of <target>`, `body yaw of <target>`, and `head yaw of <target>` (including possessive `player's body yaw`)."
    },
    example: {
      ru: `# Установить наклон и поворот взгляда без сдвига позиции
command /lookdown:
	set pitch of player to 90

command /face_north:
	set rotation of player to yaw 180 pitch 0
	send "&7Тело: &f%body yaw of player%&7, Голова: &f%head yaw of player%" to player

# Зафиксировать тело перед проигрыванием катсценной анимации
command /salute:
	teleport player to {ceremony_pos}
	lock body of player to 90
	play animation "scriptcraft:salute" on player for all players
	wait 3 seconds
	unlock body of player`,
      en: `# Set look pitch and yaw without shifting player position
command /lookdown:
	set pitch of player to 90

command /face_north:
	set rotation of player to yaw 180 pitch 0
	send "&7Body: &f%body yaw of player%&7, Head: &f%head yaw of player%" to player

# Lock body alignment cleanly during a scripted animation
command /salute:
	teleport player to {ceremony_pos}
	lock body of player to 90
	play animation "scriptcraft:salute" on player for all players
	wait 3 seconds
	unlock body of player`
    },
    since: "1.5.8", related: ["eff-teleport", "eff-player-animation", "studio-anim-editor", "expr-location"]
  },
  {
    id: "cfg-resource-priorities", category: "config",
    name: {
      ru: "Приоритеты скачивания ресурсов (экраны загрузки без черно-фиолетовых квадратов)",
      en: "Resource Download Priorities (Instant Loading-Screen Assets)"
    },
    syntax: [
      "Studio Explorer -> ПКМ по файлу/папке в resources/assets/ или resources/fonts/ -> Приоритет загрузки",
      "scriptcraft/.resource_priorities.json   (0 = обычный, 1..1000 = приоритетный)"
    ],
    desc: {
      ru: "Позволяет задать **очерёдность скачивания ресурсов при первом входе игрока на сервер**, чтобы логотипы, фоны, иконки и шрифты кастомного экрана загрузки приходили **самыми первыми** и отображались сразу без черно-фиолетового квадрата:\n• **Настройка в 1 клик в Проводнике Studio**: нажмите **ПКМ** на любом файле или целой папке внутри `resources/assets/` или `resources/fonts/` и выберите пресет — **Критический (`100`)**, **Высокий (`50`)**, **Средний (`10`)**, **Своё число (`0..1000`)** или **Сбросить (`0`)**. По умолчанию приоритетов нет (`0`). На строках дерева отображаются бейджи **`★100`** / **`▲50`**.\n• **Мгновенное горячее подключение на клиенте**: сервер сортирует очередь отправки по убыванию приоритета и начинает передачу приоритетных файлов практически сразу при входе (задержка снижена до 4 тиков). Как только приоритетный `.png` или `.ttf`/`.otf` долетает до клиента, он **мгновенно регистрируется в `TextureManager` и `NanoVgEngine`** (не дожидаясь завершения скачивания остальных 100 МБ моделей и звуков!).\n• **Без мигания missing-текстуры**: пока изображение `image \"ns:textures/gui/...\"` ещё летит в очереди скачивания, рендерер GUI/HUD аккуратно пропускает ванильную черно-фиолетовую заглушку и показывает картинку в тот же кадр, как файл дошёл.",
      en: "Lets you control **which server resources download first on a player's initial join**, so custom loading-screen backgrounds, logos, icons, and fonts arrive immediately with zero purple-black missing-texture squares:\n• **One-Click Setup in Studio Explorer**: **right-click** any file or folder under `resources/assets/` or `resources/fonts/` and choose **Critical (`100`)**, **High (`50`)**, **Medium (`10`)**, **Custom (`0..1000`)**, or **Reset (`0`)**. Default priority is `0` (normal queue). Priority items show **`★100`** / **`▲50`** badges in the Explorer tree.\n• **Instant Client Hot-Loading**: the server sorts transfer queues descending by priority and starts streaming priority assets right away (manifest delay reduced to 4 ticks). The moment a priority `.png` or `.ttf`/`.otf` finishes downloading, it **hot-registers immediately in `TextureManager` and `NanoVgEngine`** without waiting for the rest of the pack or resource reload!\n• **Zero Missing-Texture Checkerboard**: while a custom `image \"ns:textures/gui/...\"` is still downloading in the queue, the GUI/HUD renderer cleanly suppresses the vanilla purple-black checkerboard and displays the real texture on the exact frame it arrives."
    },
    example: {
      ru: `# 1. В Проводнике Studio нажмите ПКМ на папке:
#    resources/assets/myserver/textures/gui/loading/
#    -> Приоритет: Критический (100)
# 2. Точно так же можно пометить шрифт в resources/fonts/ui.ttf -> 100.
# 3. Используйте картинку прямо в экране загрузки ресурсов — она прогрузится первой!
on resource download start:
	open screen "loading_screen" to player no dim:
		image "myserver:textures/gui/loading/bg.png" at 0 0 fullscreen layer 0
		text "&bЗагрузка ресурсов... %resource_download_percent%%" at 0 70 anchor center font "fonts/ui.ttf" shadow layer 2`,
      en: `# 1. In Studio Explorer, right-click the folder:
#    resources/assets/myserver/textures/gui/loading/
#    -> Priority: Critical (100)
# 2. Optionally mark a font in resources/fonts/ui.ttf -> 100 as well.
# 3. Use the texture directly in your loading screen — it downloads and renders first!
on resource download start:
	open screen "loading_screen" to player no dim:
		image "myserver:textures/gui/loading/bg.png" at 0 0 fullscreen layer 0
		text "&bDownloading resources... %resource_download_percent%%" at 0 70 anchor center font "fonts/ui.ttf" shadow layer 2`
    },
    since: "1.5.8", related: ["event-resource-download-reload", "cfg-resourceCacheMode", "cfg-resources-cache", "vanilla-ui-hud-v140"]
  },
  {
    id: "eff-entity-visibility", category: "effects",
    name: {
      ru: "Скрытие и показ неймтегов и теней игроков/сущностей (hide/show nametag & shadow)",
      en: "Hide & Show Nametags and Shadows of Players/Entities (hide/show nametag & shadow)"
    },
    syntax: [
      "hide|show nametag|nametags [of <entity|player>] [from|for <viewer|all players>]",
      "hide|show shadow|shadows [of <entity|player>] [from|for <viewer|all players>]",
      "hide|show nametag and shadow [of <entity|player>] [from|for <viewer|all players>]",
      "hide|show all [player|entity] nametags|shadows|nametags and shadows [from|for <viewer>]",
      "reset nametag|nametags|shadow|shadows|nametag and shadow [of <entity|player>] [for <viewer>]",
      "if nametag of <entity|player> is [not] hidden|visible [for <viewer>]",
      "if shadow of <entity|player> is [not] hidden|visible [for <viewer>]"
    ],
    desc: {
      ru: "Гибкое клиент-серверное управление видимостью **неймтегов (имён над головой)** и **теней под ногами** у игроков, NPC, кастомных Geo-мобов и любых ванильных сущностей (**v1.5.9**):\n• **Точечно, массово и по зрителям**: скрывайте неймтег и/или тень у конкретного игрока/моба (`hide nametag of player`), у всех игроков на сервере (`hide all player nametags`), у всех сущностей сразу (`hide all shadows`), либо только для выбранного зрителя (`hide nametag of victim from attacker`). Поверх глобального скрытия можно точечно вернуть видимость нужным игрокам (`show nametag of player for all players`).\n• **Полный сброс и условия**: `reset nametag and shadow` возвращает ванильное отображение (глобально или для одной сущности); условия `nametag of <цель> is [not] hidden|visible` и `shadow of <цель> is [not] hidden|visible` позволяют проверять текущее состояние в `if`.\n• **Совместимость и синхронизация**: правила автоматически синхронизируются новым игрокам при входе (`EntityVisibilityPacket`), не ломают встроенное цветное RGB-освещение сущностей (`EntityRenderDispatcherMixin` отменяет именно `renderShadow`, не затрагивая `shouldRenderShadow`) и сбрасываются при выходе или остановке сервера.",
      en: "Flexible server-synced control over **overhead nametags** and **ground shadows** for players, NPCs, custom GeckoLib mobs, and any vanilla entity (**v1.5.9**):\n• **Per-Target, Global Bulk & Per-Viewer**: hide or show a specific entity's nametag and/or shadow (`hide nametag of player`), hide all player nametags (`hide all player nametags`), hide all entity shadows (`hide all shadows`), or scope the rule to specific viewers (`hide nametag of victim from attacker`). Individual targets can be explicitly revealed even while a global hide rule is active (`show nametag of player for all players`).\n• **Reset & Conditions**: `reset nametag and shadow` restores default rendering globally or per target; `nametag of <target> is [not] hidden|visible` and `shadow of <target> is [not] hidden|visible` let scripts inspect active state in `if` blocks.\n• **Compatibility & Sync**: rules sync automatically on join (`EntityVisibilityPacket`), preserve colored RGB entity lighting (`EntityRenderDispatcherMixin` cancels `renderShadow` directly without touching `shouldRenderShadow`), and clean up automatically on disconnect or server stop."
    },
    example: {
      ru: `# Скрыть неймтеги у всех игроков на RP-сервере при запуске
on load:
	hide all player nametags

# Невидимка/призрак: убрать и ник, и тень под ногами у игрока
command /ghost:
	if shadow of player is hidden:
		show nametag and shadow of player
		send "&aНик и тень снова видны!" to player
	else:
		hide nametag and shadow of player
		send "&7Ник и тень скрыты для всех!" to player

# Показать ник конкретного напарника только для одного зрителя
command /reveal <player>:
	show nametag of arg-1 for player`,
      en: `# Hide all player nametags globally on an RP server
on load:
	hide all player nametags

# Ghost toggle: hide both overhead nametag and ground shadow
command /ghost:
	if shadow of player is hidden:
		show nametag and shadow of player
		send "&aNametag and shadow restored!" to player
	else:
		hide nametag and shadow of player
		send "&7Nametag and shadow hidden for everyone!" to player

# Reveal a specific player's nametag only for the caller
command /reveal <player>:
	show nametag of arg-1 for player`
    },
    since: "1.5.9", related: ["eff-npc", "eff-rotation-body", "cond-player"]
  }
  ]
};
