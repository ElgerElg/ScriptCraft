package com.scriptcraft.lang;

import com.scriptcraft.config.ScriptCraftConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Все сообщения для игроков и консоли на двух языках (EN и RU).
 * Язык берётся из scriptcraft/config.toml (language = "en" | "ru").
 * Аргументы подставляются через String.format: %s, %d, %1$s...
 * Чтобы добавить язык, заведите ещё одну таблицу и добавьте её в {@link #table()}.
 */
public final class Messages {
    private static final Map<String, String> EN = new HashMap<>();
    private static final Map<String, String> RU = new HashMap<>();

    static {
        // --- справка (%1$s = имя корневой команды: scriptcraft / sc / script)
        add("help.header", "&6--- ScriptCraft help ---", "&6--- ScriptCraft: справка ---");
        add("help.reload", "&e/%1$s reload &7- reload config, resources and all scripts", "&e/%1$s reload &7- перечитать конфиг, ресурсы и все скрипты");
        add("help.reload_config", "&e/%1$s reload config &7- reread config.toml only", "&e/%1$s reload config &7- перечитать только config.toml");
        add("help.reload_resources", "&e/%1$s reload resources &7- reread scriptcraft/resources only", "&e/%1$s reload resources &7- перечитать только scriptcraft/resources");
        add("help.reload_one", "&e/%1$s reload <script> &7- reload one script", "&e/%1$s reload <скрипт> &7- перезагрузить один скрипт");
        add("help.enable", "&e/%1$s enable <script> &7- enable a disabled script", "&e/%1$s enable <скрипт> &7- включить выключенный скрипт");
        add("help.disable", "&e/%1$s disable <script> &7- disable a script (renames it to -name.sc)", "&e/%1$s disable <скрипт> &7- выключить скрипт (переименует в -имя.sc)");
        add("help.list", "&e/%1$s list &7- show loaded scripts, commands and errors", "&e/%1$s list &7- загруженные скрипты, команды и ошибки");
        add("help.help", "&e/%1$s help &7- this help", "&e/%1$s help &7- эта справка");
        add("help.ids", "&e/%1$s ids &7- show which registry id each script block/item got", "&e/%1$s ids &7- какой id в реестре получил каждый блок/предмет скриптов");
        add("help.give", "&e/%1$s give <players> <id> [count] &7- give a script item (mypack:crystal_block)", "&e/%1$s give <игроки> <id> [кол-во] &7- выдать предмет скрипта (mypack:crystal_block)");
        add("help.relight", "&e/%1$s relight [radius|all] &7- recalculate sky and block lighting for chunks (fixes stale 15 sky)", "&e/%1$s relight [радиус|all] &7- пересчитать свет неба и блоков в чанках (чинит залипший 15 sky)");
        add("help.aliases", "&7Aliases: /scriptcraft, /sc, /script", "&7Синонимы: /scriptcraft, /sc, /script");
        add("relight.start", "&eRecalculating sky and block lighting for %d chunk(s)...", "&eПересчитываю небесный и блочный свет в чанках: %d...");
        add("relight.done", "&aRelit %d chunk(s) in %d ms and synced lighting to nearby players", "&aОсвещение пересчитано в %d чанках за %d мс и отправлено игрокам");
        add("relight.none", "&eNo loaded chunks found to relight", "&eНе найдено загруженных чанков для пересчёта света");

        // --- перезагрузка
        add("reload.all", "&aReloaded %d script(s): %d command(s), %d error(s)", "&aПерезагружено скриптов: %d, команд: %d, ошибок: %d");
        add("reload.one", "&aReloaded script %s (%d error(s) total)", "&aСкрипт %s перезагружен (всего ошибок: %d)");
        add("reload.time", "Scripts compiled in %d ms", "Скрипты скомпилированы за %d мс");
        add("config.reloaded", "&aConfig reloaded (language: %s)", "&aКонфиг перечитан (язык: %s)");
        add("config.reload_failed", "&cCould not reload config: %s", "&cНе удалось перечитать конфиг: %s");
        // --- привязка define к слотам пула (scriptcraft:dyn_block_N / dyn_item_N)
        add("bindings.added", "&aBlock/item %s is live as %s (temporary slot; after a server and client restart it gets its real id)",
                "&aБлок/предмет %s доступен как %s (временный слот; после перезапуска сервера и клиента — настоящий id)");
        add("bindings.pool_full", "&cNo free slot for %s: the pool has %d block and %d item slots (defines removed from this world keep their slots)",
                "&cНет свободного слота для %s: в пуле %d слотов блоков и %d слотов предметов (удалённые define сохраняют слоты в этом мире)");
        add("bindings.data_reload", "&7Reloading data (tags, loot tables, recipes) for the new ids...",
                "&7Перезагружаю данные (теги, лут, рецепты) для новых id...");
        add("pool.free_block", "Free ScriptCraft block slot %d", "Свободный слот блока ScriptCraft %d");
        add("pool.script_id", "Script id: %s", "id в скрипте: %s");
        add("pool.free_item", "Free ScriptCraft item slot %d", "Свободный слот предмета ScriptCraft %d");
        add("ids.header", "&6Script id -> registry id (F3, vanilla commands, other datapacks):",
                "&6id скрипта -> id в реестре (F3, ванильные команды, чужие датапаки):");
        add("ids.entry", "&e%s &7-> &f%s", "&e%s &7-> &f%s");
        add("ids.real", "&e%s &7- &areal id", "&e%s &7- &aнастоящий id");
        add("ids.temporary", "&e%s &7-> &f%s &7(temporary slot until restart)", "&e%s &7-> &f%s &7(временный слот до перезапуска)");
        add("bindings.restart_client", "&eNew blocks/items are in temporary slots for now: %s. Restart the client to get the real ids (the server needs a restart too).",
                "&eНовые блоки/предметы пока во временных слотах: %s. Перезапустите клиент, чтобы получить настоящие id (нужен и перезапуск сервера).");
        add("ids.none", "&7No blocks or items are defined in scripts", "&7В скриптах нет блоков и предметов (define)");
        add("give.unknown", "&cUnknown item: %s", "&cНеизвестный предмет: %s");
        add("give.done", "&aGave %d x %s to %d player(s)", "&aВыдано %d x %s игрокам: %d");

        // --- включение / выключение
        add("script.not_found", "&cScript not found: %s", "&cСкрипт не найден: %s");
        add("script.is_disabled", "&cScript %s is disabled. Use enable first.", "&cСкрипт %s выключен. Сначала включите его (enable).");
        add("script.already_disabled", "&eScript %s is already disabled", "&eСкрипт %s уже выключен");
        add("script.already_enabled", "&eScript %s is already enabled", "&eСкрипт %s уже включён");
        add("script.disabled", "&aScript %s disabled (file renamed to %s). Its commands stay registered until restart and will reply that they are disabled.",
                "&aСкрипт %s выключен (файл переименован в %s). Его команды останутся в списке до перезапуска и будут отвечать, что выключены.");
        add("script.enabled", "&aScript %s enabled and loaded", "&aСкрипт %s включён и загружен");
        add("script.rename_failed", "&cCould not rename file: %s", "&cНе удалось переименовать файл: %s");
        add("script.defines_warning", "&eNote: placed blocks/items of this script stay in the world as free slots and come back when the script is enabled again",
                "&eВнимание: поставленные блоки/предметы этого скрипта остаются в мире как свободные слоты и вернутся, когда скрипт снова включат");

        // --- список
        add("list.scripts", "&6Scripts: &f%s", "&6Скрипты: &f%s");
        add("list.disabled", "&7Disabled: %s", "&7Выключены: %s");
        add("list.summary", "&7Commands: %s | blocks: %d | items: %d | variables: %d | errors: %d",
                "&7Команды: %s | блоков: %d | предметов: %d | переменных: %d | ошибок: %d");
        add("list.none", "-", "-");

        // --- выполнение
        add("command.disabled", "&cCommand /%s is disabled (its script was disabled or removed). It disappears after restart.",
                "&cКоманда /%s выключена (её скрипт выключен или удалён). Она исчезнет после перезапуска.");
        add("command.error", "&cError in /%s: %s", "&cОшибка в /%s: %s");

        // --- эффект-команды (?heal player)
        add("effectcmd.no_permission", "&cYou are not allowed to use effect commands (scriptcraft.effectcommands)",
                "&cУ вас нет права на эффект-команды (scriptcraft.effectcommands)");
        add("effectcmd.parse_error", "&cEffect command error: %s", "&cОшибка в эффект-команде: %s");
        add("effectcmd.run_error", "&cEffect command failed: %s", "&cЭффект-команда не выполнилась: %s");
        add("effectcmd.no_targets", "&eNo targets: no player matched", "&eНет целей: ни один игрок не подошёл");
        add("effectcmd.disabled", "Effect commands are off. Set effectCommands.enableEffectCommands = true and run /sc reload config",
                "Эффект-команды выключены. Поставьте effectCommands.enableEffectCommands = true и выполните /sc reload config");

        // --- эффекты
        add("target.bad_selector", "bad selector %s: %s", "ошибка в селекторе %s: %s");
        add("effect.not_number", "'%s' is not a number", "'%s' — не число");
        add("effect.bad_id", "invalid id '%s'", "некорректный id '%s'");
        add("effect.unknown_effect", "unknown potion effect %s", "неизвестный эффект %s");
        add("effect.unknown_sound", "unknown sound %s", "неизвестный звук %s");
        add("effect.unknown_item", "unknown item: %s", "неизвестный предмет: %s");
        add("var.need_value", "nothing to add", "нечего добавить");
        add("var.text_to_number", "cannot add text to the number {%s}", "нельзя прибавить текст к числу {%s}");
        add("var.not_location", "'%s' is not a location", "'%s' — не локация");
        add("var.unknown_world", "unknown world: %s", "неизвестный мир: %s");
        add("nbt.bad_path", "bad nbt path %s", "плохой путь nbt %s");
        add("nbt.need_path", "nbt path is missing", "не указан путь nbt");
        add("nbt.no_player", "no targeted player", "нет targeted player");
        add("nbt.no_entity", "no targeted entity", "нет targeted entity");
        add("nbt.no_block", "no targeted block", "нет targeted block");
        add("nbt.no_data", "this block has no nbt: %s", "у этого блока нет nbt: %s");
        add("nbt.bad_target", "bad nbt target %s", "плохая цель nbt %s");
        add("effect.commands_disabled", "command effects are disabled (allowCommandEffects = false)",
                "эффекты-команды выключены (allowCommandEffects = false)");
        add("effect.commands_need_op", "running commands from chat effect commands requires operator level 2",
                "запуск команд из эффект-команд в чате доступен только операторам (уровень 2)");
        add("expr.unknown", "&cUnknown expression: %s &7(use %%%%text%%%% for literal %%)",
                "&cНеизвестное выражение: %s &7(для обычного знака %% пишите %%%%текст%%%%)");

        // --- HUD
        add("hud.too_many", "too many HUD elements for one player (max %d)", "слишком много элементов HUD у одного игрока (максимум %d)");

        // --- ресурсы
        add("resources.reloaded", "&aResources rescanned: %d file(s), %d KB. Manifest sent to %d online player(s); they download only changed files.",
                "&aРесурсы перечитаны: файлов %d, %d КБ. Манифест отправлен игрокам онлайн: %d; они скачают только изменённое.");
        add("resources.reloaded_nosync", "&eResources rescanned: %d file(s), %d KB. Sync to clients is off (syncResourcesToClients = false).",
                "&eРесурсы перечитаны: файлов %d, %d КБ. Отправка клиентам выключена (syncResourcesToClients = false).");
        add("resources.reload_failed", "&cResource sync disabled: %s", "&cСинхронизация ресурсов отключена: %s");
        add("resources.data_hint", "&7Loot tables/tags/recipes from scriptcraft/resources/data are reloaded by vanilla /reload",
                "&7Лут/теги/рецепты из scriptcraft/resources/data перечитывает ванильная /reload");
        add("resources.reloading", "&eApplying server textures/models (one resource reload)...",
                "&eПрименяю текстуры/модели сервера (одна перезагрузка ресурсов)...");
        add("resources.too_big", "&cServer resources (%d MB) exceed server maxResourceSizeMb (%d MB) - not downloaded",
                "&cРесурсы сервера (%d МБ) больше лимита сервера maxResourceSizeMb (%d МБ) — не скачаны");

        add("log.title", "Journal", "Журнал");
        add("log.empty", "No script errors", "Ошибок в скриптах нет");
        add("log.reason", "Reason", "Причина");
        add("log.runtime", "while running", "во время игры");
        add("log.no_file", "The file text is not available", "Текста файла нет");
        add("log.line_missing", "(line is outside the shown fragment)", "(строка за пределами фрагмента)");
        add("log.settings", "Notifications", "Уведомления");
        add("log.key", "Open key", "Клавиша");
        add("log.key_wait", "Press a key. Esc cancels", "Нажмите клавишу. Esc — отмена");
        add("log.time", "Hide after", "Скрывать через");
        add("log.size", "Size", "Размер");
        add("log.place", "Position", "Позиция");
        add("log.place.chat", "By the chat", "У чата");
        add("log.place.tl", "Top left", "Сверху слева");
        add("log.place.tr", "Top right", "Сверху справа");
        add("log.place.br", "Bottom right", "Снизу справа");
        add("log.sample", "&7reloaded menu.sc", "&7скрипт menu.sc перезагружен");
        add("log.errors_toast", "&e%d script error(s). Open the journal.", "&eОшибок в скриптах: %d. Откройте журнал.");
        add("log.runtime_toast", "&cError in %s: %s", "&cОшибка в %s: %s");

        add("studio.home", "Home", "Главная");
        add("studio.journal", "Journal", "Журнал");
        add("studio.patches", "Patches and versions", "Патчи и версии");
        add("studio.p1", "0.4.7 — shared studio — studio permission — command arguments", "0.4.7 — совместная студия — право студии — аргументы команд");
        add("studio.copy", "Copy", "Копия");
        add("studio.copy_sel", "Copy sel.", "Коп. выдел.");
        add("studio.copy_all", "All", "Все");
        add("studio.copy_hint", "Copy selected text (Ctrl+C) or this entry", "Копировать выделенный текст (Ctrl+C) или запись");
        add("studio.copy_all_hint", "Copy every journal error", "Копировать все ошибки журнала");
        add("studio.copy_line", "Copy line", "Копировать строку");
        add("studio.copy_entry", "Copy entry", "Копировать всю запись");
        add("studio.copy_reason", "Copy reason", "Копировать причину");
        add("studio.select_all", "Select all (Ctrl+A)", "Выделить всё (Ctrl+A)");
        add("studio.copied", "Copied", "Скопировано");
        add("fn.unknown", "unknown function %s", "неизвестная функция %s");
        add("fn.arity", "%s needs %d arguments, got %d", "%s ждёт аргументов: %d, а передано %d");
        add("fn.depth", "function calls are nested too deep", "функции вложены слишком глубоко");
        add("fn.player", "argument %s: player is not online", "аргумент %s: игрока нет в сети");
        add("fn.type", "argument %s is not a %s", "аргумент %s — не %s");
        add("effect.unknown_block", "unknown block %s", "неизвестный блок %s");
        add("effect.no_block", "not looking at a block", "вы не смотрите на блок");
        add("effect.ban_unknown", "cannot ban %s: this server has not seen that player", "нельзя забанить %s: сервер не видел этого игрока");
        add("effect.bad_slot", "bad inventory slot %s", "неверный слот инвентаря %s");
        add("lp.mod", "LuckPerms: mod", "LuckPerms: мод");
        add("lp.plugin", "LuckPerms: plugin", "LuckPerms: плагин");
        add("lp.both", "LuckPerms: mod and plugin", "LuckPerms: мод и плагин");
        add("lp.api", "LuckPerms: api", "LuckPerms: api");
        add("lp.none", "LuckPerms: no", "LuckPerms: нет");
        add("lp.missing", "LuckPerms is not installed", "LuckPerms не установлен");
        add("lp.empty", "LuckPerms: empty value", "LuckPerms: пустое значение");
        add("lp.bad_group", "bad group name %s", "неверное имя группы %s");
        add("lp.fail", "LuckPerms call failed: %s", "вызов LuckPerms не удался: %s");
        add("lp.no_profile", "LuckPerms: this server has not seen %s", "LuckPerms: сервер не видел %s");
        add("studio.links", "Links", "Ссылки");
        add("studio.link.github", "GitHub", "GitHub");
        add("studio.link.docs", "Documentation", "Документация");
        add("studio.link.examples", "Script examples", "Примеры скриптов");
        add("studio.link.folder", "Open the scripts folder", "Открыть папку скриптов");
        add("studio.about", "Mod", "О моде");
        add("studio.tag.1", "ready to craft?", "готовы крафтить?");
        add("studio.tag.2", "scripts instead of plugins", "скрипты вместо плагинов");
        add("studio.tag.3", "your server, your rules", "свой сервер, свои правила");
        add("studio.tag.4", "write a .sc file and it works", "напиши .sc — и оно работает");
        add("studio.tag.5", "Forge, but in plain words", "Forge, но человеческим языком");
        add("studio.active", "Active errors", "Активные ошибки");
        add("studio.history", "History", "История");
        add("studio.ask.close", "Close %s without saving?", "Закрыть %s без сохранения?");
        add("studio.ask.delete", "Delete %s from the server?", "Удалить %s с сервера?");
        add("studio.ask.yes", "Yes", "Да");
        add("studio.ask.no", "No", "Нет");
        add("studio.deleted", "Deleted %s", "Удалено %s");
        add("studio.delete_failed", "&cCould not delete: %s", "&cНе удалось удалить: %s");
        add("studio.dev", "Developer", "Разработчик");
        add("studio.role", "author of the mod", "автор мода");
        add("studio.hint", "Open a script with + or File. On a server these are the server's scripts; in singleplayer, the local ones.", "Откройте скрипт кнопкой + или меню «Файл». На сервере это его скрипты, в одиночной игре — локальные.");
        add("studio.parser", "Parser: events — yellow, the words if and else — blue, a whole quoted text — green. & colours work only inside quotes. Hover a texture marker for the image.", "Парсер: события — жёлтый, слова if и else — синие, весь текст в кавычках — зелёный. Цвета & только внутри кавычек. Наведите на текстуру, чтобы увидеть картинку.");
        add("studio.loading", "Loading...", "Загрузка...");
        add("studio.empty", "No scripts on this server yet", "На этом сервере пока нет скриптов");
        add("studio.find", "Find", "Найти");
        add("studio.find_replace", "Find & Replace", "Найти и заменить");
        add("studio.replace", "Replace", "Заменить");
        add("studio.replace_all", "All", "Все");
        add("studio.replaced", "Replaced: %d", "Заменено: %d");
        add("studio.panel.title", "Tools & Syntax", "Поиск и синтаксис");
        add("studio.opt.case", "Match case", "Учитывать регистр");
        add("studio.opt.word", "Whole word", "Целое слово");
        add("studio.opt.syntax", "Syntax highlight", "Подсветка синтаксиса");
        add("studio.opt.colors", "& colors in quotes", "Цвета & в кавычках");
        add("studio.opt.indent", "Auto-indent", "Автоотступ");
        add("studio.opt.lines", "Line numbers", "Номера строк");
        add("studio.opt.curline", "Active line", "Активная строка");
        add("studio.opt.preview", "Texture preview", "Превью текстур");
        add("studio.m.tools", "Tools & Syntax", "Панель редактора");
        add("studio.sidebar.files", "Explorer", "Проводник");
        add("studio.sidebar.side", "Explorer side", "Сторона проводника");
        add("studio.sidebar.left", "Left", "Слева");
        add("studio.sidebar.right", "Right", "Справа");
        add("studio.exp.mkdir", "New folder", "Новая папка");
        add("studio.exp.rename", "Rename (F2)", "Переименовать (F2)");
        add("studio.exp.delete", "Delete selected (Del)", "Удалить выбранное (Del)");
        add("studio.exp.cut", "Cut (Ctrl+X)", "Вырезать (Ctrl+X)");
        add("studio.exp.copy", "Copy (Ctrl+C)", "Копировать (Ctrl+C)");
        add("studio.exp.paste", "Paste here (Ctrl+V)", "Вставить сюда (Ctrl+V)");
        add("studio.exp.move_up", "Move to parent folder (..)", "Переместить на уровень выше (..)");
        add("studio.exp.open_anim", "Open in 3D Animator", "Открыть в 3D-аниматоре");
        add("studio.exp.open_model", "Preview 3D Model", "Просмотр 3D-модели");
        add("studio.exp.cut_toast", "&eCut %d item(s) — open target folder and press Ctrl+V", "&eВырезано элементов: %d — откройте папку и нажмите Ctrl+V");
        add("studio.exp.copy_toast", "&aCopied %d item(s) — press Ctrl+V to paste", "&aСкопировано элементов: %d — нажмите Ctrl+V для вставки");
        add("studio.exp.moved_toast", "&aMoved %d item(s)", "&aПеремещено элементов: %d");
        add("studio.exp.copied_toast", "&aPasted %d item(s)", "&aВставлено копий: %d");
        add("studio.exp.ask_delete_many", "Delete %d selected items?", "Удалить выбранные элементы (%d шт.)?");
        add("studio.anim.open_btn", "✦ 3D Anim", "✦ В 3D-аниматор");
        add("studio.anim.open_btn_tip", "Open this JSON file in the 3D Player Animation Editor", "Открыть этот JSON-файл в 3D-редакторе анимаций игрока");
        add("studio.exp.toggle", "Enable / disable script", "Вкл / выкл скрипт");
        add("studio.exp.upload_hint", "Drag & drop files onto the window to upload", "Перетащите файлы в окно для загрузки на сервер");
        add("studio.exp.uploaded", "Uploaded: %s", "Загружено: %s");
        add("studio.exp.folder_name", "folder name", "имя папки");
        add("studio.exp.ask_delete", "Delete %s?", "Удалить %s?");
        add("studio.m.spaces_to_tabs", "Spaces -> Tabs", "Пробелы -> TAB");
        add("studio.m.tabs_to_spaces", "Tabs -> Spaces", "TAB -> Пробелы");
        add("studio.converted_indent", "Updated lines: %d", "Обновлено строк: %d");
        add("studio.set.editor", "Editor", "Редактор");
        add("studio.set.language", "Mod language", "Язык мода");
        add("studio.set.autocomplete", "Autocomplete", "Автодополнение");
        add("studio.set.autoclose", "Auto-close brackets & quotes", "Автозакрытие скобок и кавычек");
        add("studio.set.hotkeys", "Hotkeys", "Горячие клавиши");
        add("studio.set.reset_keys", "Reset keys", "Сбросить");
        add("studio.set.press_key", "Press combo...", "Нажмите клавишу...");
        add("studio.goto", "Go to line", "Перейти к строке");
        add("studio.hk.save", "Save", "Сохранить");
        add("studio.hk.saveAll", "Save all", "Сохранить всё");
        add("studio.hk.reload", "Reload script", "Перезагрузить");
        add("studio.hk.find", "Find", "Найти");
        add("studio.hk.replace", "Replace", "Заменить");
        add("studio.hk.undo", "Undo", "Отменить");
        add("studio.hk.redo", "Redo", "Вернуть");
        add("studio.hk.comment", "Comment line", "Комментарий #");
        add("studio.hk.duplicate", "Duplicate line", "Дублировать строку");
        add("studio.hk.gotoLine", "Go to line", "К строке");
        add("studio.hk.moveUp", "Move line up", "Строку вверх");
        add("studio.hk.moveDown", "Move line down", "Строку вниз");
        add("studio.hk.toggleSidebar", "Toggle sidebar", "Сайдбар файлов");
        add("studio.hk.lockToggle", "Lock / Unlock (Ctrl+L)", "Блок / Разблок (Ctrl+L)");
        add("studio.hk.autocomplete", "Autocomplete", "Автодополнение");
        add("studio.none", "not found", "не найдено");
        add("studio.unsaved", "&eUnsaved edits stayed in the editor", "&eНесохранённые правки остались в редакторе");
        add("studio.read_failed", "&cCould not read %s", "&cНе удалось прочитать %s");
        add("studio.bad_name", "&cBad script name: %s", "&cНеподходящее имя скрипта: %s");
        add("studio.too_large", "&cFile %s is too large (max %d MB)", "&cФайл %s слишком большой (макс. %d МБ)");
        add("studio.save_failed", "&cSave failed: %s", "&cНе удалось сохранить: %s");
        add("studio.saved_disabled", "&eSaved %s (the script is disabled, so it was not reloaded)", "&eСохранено %s (скрипт выключен, поэтому не перезагружался)");
        add("studio.saved_no_reload", "&aSaved %s &7(auto-reload is off)", "&aСохранено %s &7(авто-перезагрузка выкл.)");
        add("studio.reload_disabled", "&eScript %s is disabled", "&eСкрипт %s выключен");
        add("studio.denied", "&cThe studio needs operator level or the scriptcraft.studio permission", "&cСтудия доступна оператору или с правом scriptcraft.studio");
        add("studio.stale", "&eA newer copy of the script was kept", "&eОставлена более свежая копия скрипта");
        add("studio.new_name", "name.sc", "имя.sc");
        add("studio.m.file", "File", "Файл");
        add("studio.m.edit", "Edit", "Правка");
        add("studio.m.search", "Search", "Поиск");
        add("studio.m.view", "View", "Вид");
        add("studio.m.reload", "Reload", "Перезагрузка");
        add("studio.m.reload_current", "This script", "Этот скрипт");
        add("studio.m.reload_scripts", "All scripts", "Все скрипты");
        add("studio.m.reload_resources", "Resources", "Ресурсы");
        add("studio.m.reload_config", "Config", "Конфиг");
        add("studio.res_changed_hint", "&eResources modified — open Reload -> Resources to push to all players",
                "&eРесурсы изменены — нажмите «Перезагрузка -> Ресурсы» для отправки всем игрокам");
        add("studio.open_in_editor", "Edit", "В редактор");
        add("studio.open_in_editor_hint", "Open this script in the live editor", "Открыть этот скрипт в редакторе");
        add("studio.m.enc", "Encoding", "Кодировки");
        add("studio.m.new", "New script", "Новый скрипт");
        add("studio.m.open", "Open", "Открыть");
        add("studio.m.save", "Save", "Сохранить");
        add("studio.m.save_all", "Save all", "Сохранить всё");
        add("studio.m.close", "Close tab", "Закрыть вкладку");
        add("studio.m.delete", "Delete script", "Удалить скрипт");
        add("studio.m.exit", "Close window", "Закрыть окно");
        add("studio.m.undo", "Undo", "Отменить");
        add("studio.m.redo", "Redo", "Вернуть");
        add("studio.m.cut", "Cut", "Вырезать");
        add("studio.m.copy", "Copy", "Копировать");
        add("studio.m.paste", "Paste", "Вставить");
        add("studio.m.all", "Select all", "Выделить всё");
        add("studio.m.find", "Find", "Найти");
        add("studio.m.full", "Fullscreen", "На весь экран");
        add("studio.m.window", "Window", "Окно");
        add("studio.m.utf", "UTF-8", "UTF-8");
        add("studio.profiler", "Profiler", "Профайлер");
        add("studio.profiler.on", "● Recording", "● Запись активна");
        add("studio.profiler.off", "○ Paused", "○ Запись на паузе");
        add("studio.profiler.reset", "Reset", "Сброс");
        add("studio.profiler.empty", "No script executions recorded yet", "Пока нет данных о выполнении скриптов");
        add("studio.profiler.disabled", "Server profiler is paused", "Серверный профайлер на паузе");
        add("studio.prof.card.tps", "SERVER TPS & MSPT", "НАГРУЗКА СЕРВЕРА (TPS)");
        add("studio.prof.card.tps_sub", "%.1f%% of 50 ms budget", "%.1f%% от бюджета 50 мс");
        add("studio.prof.card.scripts", "SCRIPTCRAFT LOAD", "НАГРУЗКА СКРИПТОВ");
        add("studio.prof.card.scripts_sub", "%.2f%% of tick · %d handlers", "%.2f%% тика · секций: %d");
        add("studio.prof.card.ram", "JVM MEMORY (RAM)", "ПАМЯТЬ СЕРВЕРА (RAM)");
        add("studio.prof.card.ram_sub", "Alloc: %d MB · Free: %d%%", "Выделено: %d МБ · Своб: %d%%");
        add("studio.prof.card.active", "ACTIVE SCRIPTS", "АКТИВНЫЕ СКРИПТЫ");
        add("studio.prof.card.active_val", "%d enabled", "%d включено");
        add("studio.prof.card.active_sub", "Off: %d · Cmds: %d · Vars: %d", "Выкл: %d · Команд: %d · Перем: %d");
        add("studio.prof.panel.scripts", "LIVE SCRIPT PROFILER", "ПРОФАЙЛЕР СКРИПТОВ В РЕАЛЬНОМ ВРЕМЕНИ");
        add("studio.prof.panel.specs", "SERVER SPECS & TELEMETRY", "ТЕХ. ХАРАКТЕРИСТИКИ СЕРВЕРА");
        add("studio.prof.spec.cpu", "CPU & Load", "Процессор и CPU");
        add("studio.prof.spec.cpu_val", "%d cores · JVM: %s · OS: %s", "Ядер: %d · JVM: %s · ОС: %s");
        add("studio.prof.spec.world", "Players & Worlds", "Игроки и миры");
        add("studio.prof.spec.world_val", "Online: %d / %d · Worlds: %d", "Онлайн: %d / %d · Миров: %d");
        add("studio.prof.spec.chunks", "Chunks & Entities", "Чанки и сущности");
        add("studio.prof.spec.chunks_val", "Chunks: %d · Entities: %d", "Чанков: %d · Сущностей: %d");
        add("studio.prof.spec.defs", "Custom Content", "Контент и ошибки");
        add("studio.prof.spec.defs_val", "Blocks: %d · Items: %d · 3D: %d · Err: %d", "Блоков: %d · Предм: %d · 3D: %d · Ошиб: %d");
        add("studio.prof.spec.jvm", "Runtime & Uptime", "Среда и аптайм");
        add("studio.prof.spec.jvm_val", "Java %s · Uptime: %s", "Java %s · Работает: %s");
        add("studio.prof.spec.graph", "SERVER MSPT HISTORY (40s)", "ГРАФИК ВРЕМЕНИ ТИКА MSPT (40с)");
        add("studio.prof.calls_s", "%d calls/s · avg %.2f ms · max %.2f ms", "%d выз/с · сред %.2f · макс %.2f мс");
        add("studio.prof.calls_tot", "%d calls · avg %.2f ms · max %.2f ms", "%d выз · сред %.2f · макс %.2f мс");
        add("studio.bm.title", "★ Bookmarks", "★ Закладки");
        add("studio.bm.add_tip", "Bookmark selected item or current folder", "Добавить выделенное или текущую папку в закладки");
        add("studio.bm.empty", "Drag files/folders here or click +★", "Перетащите сюда или нажмите +★");
        add("studio.bm.pin", "★ Add to bookmarks", "★ В закладки");
        add("studio.bm.unpin", "★ Remove bookmark", "★ Убрать из закладок");
        add("studio.bm.drop_here", "★ Drop to pin in Bookmarks", "★ Отпустите, чтобы закрепить");
        add("studio.exp.here_peers", "Browsing this folder: %s", "Сейчас в этой папке: %s");
        add("studio.exp.peer_in_dir", "%s · in folder %s", "%s · в папке %s");
        add("studio.exp.peer_editing", "%s · editing %s", "%s · редактирует %s");
        add("studio.exp.peer_drag_to", "⇄ %s moving %s → %s", "⇄ %s: %s → %s");
        add("studio.exp.peer_drag", "⇄ %s dragging %s", "⇄ %s тянет %s");
        add("studio.exp.peer_cut", "✂ %s cut %s", "✂ %s вырезал %s");
        add("studio.exp.peer_rename", "✎ %s renaming %s", "✎ %s переименовывает %s");
        add("studio.exp.peer_new", "+ %s creating in %s", "+ %s создаёт в %s");
        add("studio.set.profiler", "Show Profiler in Studio", "Показывать профайлер в студии");
        add("studio.set.auto_reload", "Auto-reload on save", "Авто-перезагрузка");
        add("studio.set.yellow_linter", "Yellow linter (warnings)", "Жёлтый линтер");
        add("studio.set.editor_color", "Editor color", "Цвет редактора");
        add("studio.set.libs", "Libraries & Integrations", "Библиотеки и интеграции");
        add("studio.lib.loaded", "Loaded", "Загружена");
        add("studio.lib.missing", "Not loaded", "Не загружена");
        add("studio.history", "History", "История");
        add("studio.history.title", "History: %s (%d d.)", "История: %s (%d дн.)");
        add("studio.history.title_forever", "History: %s (forever)", "История: %s (без автоудаления)");
        add("studio.history.empty", "No saved versions yet", "Пока нет сохранённых версий");
        add("studio.history.restore", "Restore", "Восстановить");
        add("studio.history.delete", "Delete", "Удалить");
        add("studio.history.copy", "Copy", "Копировать");
        add("studio.history.copy_all", "Copy all", "Копировать всё");
        add("studio.history.copy_hint", "Copy selected text (Ctrl+C) or snapshot", "Копировать выделенное (Ctrl+C) или весь снимок");
        add("studio.history.copy_all_hint", "Copy full snapshot code", "Копировать весь код этого снимка");
        add("studio.history.restored", "&aRestored version of %s", "&aВосстановлена версия %s");
        add("studio.history.lines", "%d lines", "%d строк");
        add("studio.m.gui_editor", "Editor", "Редактор");
        add("studio.gui.btn", "❖ Editor", "❖ Редактор");
        add("studio.gui.code_btn", "</> Code", "</> Код");
        add("studio.animator", "Animation", "Анимация");
        add("studio.anim.save", "Save", "Сохр.");
        add("studio.anim.tool.rot", "↻ Rotate", "↻ Поворот");
        add("studio.anim.tool.pos", "✥ Move", "✥ Сдвиг");
        add("studio.anim.tool.scale", "⤢ Scale", "⤢ Размер");
        add("studio.anim.tool.bend", "⌒ Bend", "⌒ Изгиб");
        add("studio.anim.to_script", "→ .sc", "→ В скрипт");
        add("studio.anim.test_world", "▶ In-game", "▶ В игре");
        add("studio.anim.stop_world", "■ Stop", "■ Стоп");
        add("studio.anim.bones", "Skeleton (1-9)", "Скелет (1-9)");
        add("studio.anim.bone.body", "Body (Root)", "Всё тело");
        add("studio.anim.bone.torso", "Torso", "Торс");
        add("studio.anim.bone.head", "Head", "Голова");
        add("studio.anim.bone.rarm", "Right Arm", "Правая рука");
        add("studio.anim.bone.larm", "Left Arm", "Левая рука");
        add("studio.anim.bone.rleg", "Right Leg", "Правая нога");
        add("studio.anim.bone.lleg", "Left Leg", "Левая нога");
        add("studio.anim.bone.ritem", "Right Item", "Прав. предмет");
        add("studio.anim.bone.litem", "Left Item", "Лев. предмет");
        add("studio.anim.sec.rot", "Rotation (°)", "Поворот (°)");
        add("studio.anim.sec.pos", "Position (px)", "Позиция (px)");
        add("studio.anim.sec.scale", "Scale (×)", "Размер (×)");
        add("studio.anim.next.label", "Transition to:", "Переход на анимацию:");
        add("studio.anim.next.none", "— None —", "— Нет —");
        add("studio.anim.tip.next", "Auto-transition into another animation (e.g. idle) when ONCE playback finishes", "Автопереход на другую анимацию (например idle) после окончания ONCE");
        add("studio.anim.tip.next_fade", "Crossfade duration in ticks into the next animation", "Длительность плавного перехода (кроссфейда) в тиках");
        add("studio.anim.loop", "Loop", "Цикл");
        add("studio.anim.tl.bones", "Bones", "Кости");
        add("studio.anim.tl.channels", "Channels", "Каналы");
        add("studio.anim.open_title", "Open Server Animation (.json)", "Открыть анимацию с сервера (.json)");
        add("studio.anim.open_empty", "No animations in resources/assets/*/player_animation/", "В resources/assets/*/player_animation/ пока нет анимаций");
        add("studio.anim.new_title", "New Player Animation", "Новая анимация игрока");
        add("studio.anim.name", "Name", "Имя");
        add("studio.anim.create_btn", "Create", "Создать");
        add("studio.anim.hk.title", "Animation Editor Hotkeys & Mouse", "Горячие клавиши и мышь (Редактор анимаций)");
        add("studio.anim.vp.1p_badge", "1st Person Preview  |  Click [1P] or [F] to exit", "Вид от 1-го лица  |  [1P] или [F] — обычный 3D-вид");
        add("studio.anim.no_pa_banner", "Preview mode (install PlayerAnimator + Bendy-lib for curved limbs & in-game playback)",
                "Автономный 3D-режим (установите PlayerAnimator + Bendy-lib для изгиба конечностей и игры)");
        add("studio.anim.tip.open", "Open existing .json animation from server resources", "Открыть .json анимацию из ресурсов сервера");
        add("studio.anim.tip.new", "Create new animation (namespace:name)", "Создать новую анимацию (namespace:имя)");
        add("studio.anim.tip.mirror", "Mirror left/right pose at current tick", "Отзеркалить позу лево ⇄ право на текущем кадре");
        add("studio.anim.tip.1p", "First-person camera preview", "Предпросмотр камеры от 1-го лица");
        add("studio.anim.tip.cam", "Reset 3D camera", "Сбросить 3D-камеру");
        add("studio.anim.tip.help", "Hotkeys & mouse controls", "Горячие клавиши и управление мышью");
        add("studio.anim.tip.to_script", "Insert 'play animation' into open .sc script or clipboard", "Вставить 'play animation' в открытый скрипт или буфер");
        add("studio.anim.tip.test_world", "Play current animation on your player in-world", "Проиграть текущую анимацию на вашем игроке в мире");
        add("studio.anim.tip.stop_world", "Stop test animation on your player in-world", "Остановить тестовую анимацию на вашем игроке в мире");
        add("studio.anim.tip.vis", "Show / hide bone in preview", "Показать / скрыть часть тела в превью");
        add("studio.anim.tip.insert_key", "Keyframe selected bone at playhead", "Поставить ключевой кадр выбранной кости");
        add("studio.anim.tip.reset_bone", "Reset bone to neutral (0) at playhead", "Сбросить кость в 0 на текущем кадре");
        add("studio.anim.tip.ease", "Select interpolation curve (SMOOTH spline + 31 Easing curves)", "Выбрать кривую сглаживания (SMOOTH сплайн + 31 кривая Ease)");
        add("studio.anim.tip.loop", "Loop animation from endTick back to returnTick", "Зациклить анимацию с возвратом на кадр Ret");
        add("studio.anim.tip.scrub", "Drag left/right with mouse to scrub value smoothly", "Тяните мышкой влево/вправо для плавного изменения");
        add("studio.anim.tip.kftog", "Add or remove keyframe on this axis", "Добавить / удалить ключ на этой оси");
        add("studio.anim.tip.speed", "Cycle playback speed", "Скорость воспроизведения");
        add("studio.anim.tip.tl_mode", "Switch between all bones view and channels of selected bone", "Переключить вид: все кости / каналы выбранной кости");
        add("studio.anim.saved", "&aSaved & synced animation &f%s", "&aАнимация &f%s &aсохранена и синхронизирована!");
        add("studio.anim.loaded", "&aOpened animation &f%s", "&aОткрыта анимация &f%s");
        add("studio.anim.load_err", "&cFailed to parse animation: %s", "&cНе удалось разобрать JSON анимации: %s");
        add("studio.anim.mirrored", "&eMirrored pose at current tick", "&eПоза отзеркалена на текущем кадре");
        add("studio.anim.playing_world", "&aPlaying &f%s &aon your character", "&aПроигрываю &f%s &aна вашем персонаже");
        add("studio.anim.stopped_world", "&eStopped test animation on your character", "&eТестовая анимация на персонаже остановлена");
        add("studio.anim.panel.detach", "Detach panel (free move & resize)", "Отсоединить панель (свободное перемещение и размер)");
        add("studio.anim.panel.dock", "Dock panel back to screen edge", "Привязать панель обратно к краю экрана");
        add("studio.anim.panel.collapse", "Collapse panel", "Свернуть панель");
        add("studio.anim.panel.expand", "Expand panel", "Развернуть панель");
        add("studio.anim.tl.title", "Timeline", "Таймлайн");
        add("studio.anim.need_pa", "&eInstall PlayerAnimator on client for in-world playback", "&eУстановите мод PlayerAnimator на клиент для проигрывания в мире");
        add("studio.anim.inserted_code", "&aInserted 'play animation' into &f%s", "&aСтрока 'play animation' вставлена в &f%s");
        add("studio.anim.copied_code", "&aCopied: &f%s", "&aСкопировано: &f%s");
        add("studio.audio.title", "Studio OGG Audio Player", "Аудиоплеер OGG в Студии");
        add("studio.audio.vol", "Volume", "Громкость");
        add("studio.audio.insert", "To script", "В скрипт");
        add("studio.geo.open_btn", "◈ 3D Model", "◈ 3D Модель");
        add("studio.geo.code_btn", "✎ JSON", "✎ JSON");
        add("studio.geo.open_tip", "Interactive 3D model preview (GeckoLib .geo & Minecraft JSON models)", "Интерактивный просмотр 3D-модели (GeckoLib .geo и обычные JSON-модели)");
        add("studio.geo.no_model", "No valid 3D geometry (.geo.json or Minecraft model JSON) found in this file", "В файле не найдена 3D-модель (.geo.json или Minecraft JSON-модель)");
        add("studio.exp.play_ogg", "Open in OGG Audio Player", "Открыть в OGG-аудиоплеере");
        add("studio.lock.lock", "🔒 Lock (Ctrl+L)", "🔒 Заблокировать (Ctrl+L)");
        add("studio.lock.unlock", "🔓 Unlock (Ctrl+L)", "🔓 Разблокировать (Ctrl+L)");
        add("studio.lock.lock_folder", "🔒 Lock folder (Ctrl+L)", "🔒 Заблокировать папку (Ctrl+L)");
        add("studio.lock.unlock_folder", "🔓 Unlock folder (Ctrl+L)", "🔓 Разблокировать папку (Ctrl+L)");
        add("studio.lock.lock_file", "🔒 Lock file (Ctrl+L)", "🔒 Заблокировать файл (Ctrl+L)");
        add("studio.lock.unlock_file", "🔓 Unlock file (Ctrl+L)", "🔓 Разблокировать файл (Ctrl+L)");
        add("studio.lock.lock_range", "🔒 Lock field (Ctrl+L)", "🔒 Блок поля (Ctrl+L)");
        add("studio.lock.unlock_range", "🔓 Unlock field (Ctrl+L)", "🔓 Разблок. поле (Ctrl+L)");
        add("studio.lock.admin_unlock", "🔓 Force unlock (admin)", "🔓 Снять блок (admin)");
        add("studio.lock.locked_ok", "&eLocked &f%s &efrom other editors", "&eЗаблокировано от чужих правок: &f%s");
        add("studio.lock.unlocked_ok", "&aUnlocked &f%s", "&aБлокировка снята: &f%s");
        add("studio.lock.range_locked_ok", "&eLocked field in &f%s &7(Ln %d–%d)", "&eЗаблокировано поле в &f%s &7(стр. %d–%d)");
        add("studio.lock.range_unlocked_ok", "&aUnlocked field in &f%s &7(Ln %d–%d)", "&aСнята блокировка поля в &f%s &7(стр. %d–%d)");
        add("studio.lock.denied", "&cLocked by &f%s &7(read-only)", "&cЗаблокировано разработчиком &f%s &7(только чтение)");
        add("studio.lock.range_denied", "&cLines %d–%d are locked by &f%s", "&cСтроки %d–%d заблокированы: &f%s");
        add("studio.lock.unlock_denied", "&cOnly &f%s &cor permission &escriptcraft.admin_unlock &ccan unlock this!", "&cРазблокировать может только &f%s &cили право &escriptcraft.admin_unlock&c!");
        add("studio.lock.badge_tip", "🔒 Locked by %s (Ctrl+L)", "🔒 Заблокировал: %s (Ctrl+L)");
        add("studio.lock.range_tip", "🔒 Locked field Ln %d–%d: %s (Ctrl+L)", "🔒 Поле стр. %d–%d заблокировал: %s (Ctrl+L)");
        add("studio.lock.has_ranges_tip", "🔒 %d locked field(s) inside", "🔒 Заблокировано полей внутри: %d");
        add("studio.lock.readonly_bar", "🔒 LOCKED BY %s (READ-ONLY)", "🔒 БЛОК: %s (ТОЛЬКО ЧТЕНИЕ)");
        add("studio.lock.config", "🔒 Access / Lock (Ctrl+L)", "🔒 Доступ / Блок (Ctrl+L)");
        add("studio.lock.perms_updated", "&aUpdated lock access for &f%s", "&aОбновлены права доступа для &f%s");
        add("studio.lock.view_denied", "&cViewing &f%s &cis blocked by &f%s", "&cПросмотр &f%s &cзапрещён разработчиком &f%s");
        add("studio.lock.copy_denied", "&cCopying from &f%s &cis blocked by &f%s", "&cКопирование (Ctrl+C) из &f%s &cзапрещено разработчиком &f%s");
        add("studio.lock.explorer_denied", "&cExplorer actions on &f%s &care blocked by &f%s", "&cДействия в проводнике с &f%s &cзапрещены разработчиком &f%s");
        add("studio.lock.modal_title", "Access Control (Lock)", "Управление доступом (Блокировка)");
        add("studio.lock.perm_view", "View content", "Просмотр ресурсов и кода");
        add("studio.lock.perm_view_desc", "Open files, inspect scripts, 3D models, images & audio", "Открытие скриптов, ресурсов, 3D-моделей, картинок и аудио");
        add("studio.lock.perm_copy", "Copy (Ctrl+C)", "Копирование (Ctrl+C)");
        add("studio.lock.perm_copy_desc", "Allow Ctrl+C copying inside code & text editors", "Разрешить копирование текста через Ctrl+C в редакторе");
        add("studio.lock.perm_explorer", "Explorer actions", "Взаимодействие в проводнике");
        add("studio.lock.perm_explorer_desc", "Drag & drop move, RMB copy/paste, cut, delete, rename", "Перемещение, копирование/вставка ПКМ, вырезка, удаление, переименование");
        add("studio.lock.perm_edit", "Editing & saving", "Редактирование и сохранение");
        add("studio.lock.perm_edit_desc", "Modify file contents, toggle script ON/OFF, GUI editor", "Изменение кода, вкл/выкл скрипта, правка в редакторе GUI");
        add("studio.lock.locked_overlay", "🔒 Viewing & access locked by %s", "🔒 Просмотр и доступ заблокированы: %s");
        add("studio.act.files", "Files (Tree & Bookmarks)", "Файлы (Дерево и закладки)");
        add("studio.act.outline", "Outline (Script structure)", "Структура открытого скрипта");
        add("studio.act.assets", "Assets (Textures, Sounds, 3D)", "Ассеты (Текстуры, Звуки, 3D)");
        add("studio.act.trash", "Trash (.trash/)", "Корзина (.trash/)");
        add("studio.exp.filter_ph", "Filter files...", "Фильтр...");
        add("studio.exp.view_tree", "Switch to Grid view (thumbnails)", "Переключить в режим Сетки (плитки)");
        add("studio.exp.view_grid", "Switch to Tree / List view", "Переключить в режим Дерева / Списка");
        add("studio.exp.quick_open_ph", "Type file name or @symbol (Ctrl+P)...", "Имя файла или @символ (Ctrl+P)...");
        add("studio.exp.quick_empty", "No matching files or symbols", "Ничего не найдено");
        add("studio.exp.smart_drop_code", "✦ Drop to insert code snippet", "✦ Отпустите для вставки кода");
        add("studio.exp.smart_drop_gui", "✦ Drop to add Image widget", "✦ Отпустите для добавления картинки");
        add("studio.trash.empty", "Trash is empty", "Корзина пуста");
        add("studio.trash.restore", "Restore to original folder", "Восстановить на прежнее место");
        add("studio.trash.purge", "Delete permanently", "Удалить навсегда");
        add("studio.trash.clear_all", "Empty", "Очистить");
        add("studio.trash.restored", "&aRestored from trash: &f%s", "&aВосстановлено из корзины: &f%s");
        add("studio.trash.moved", "&eMoved to trash: &f%s", "&eПеремещено в корзину: &f%s");
        add("studio.outline.empty", "Open a .sc script to view its structure", "Откройте .sc скрипт для просмотра структуры");
        add("studio.anim.mode.label", "Playback:", "Проигрывание:");
        add("studio.anim.mode.once", "Play once", "Один раз");
        add("studio.anim.mode.hold_last", "Hold on last frame", "Стоп на посл. кадре");
        add("studio.anim.mode.loop", "Looping", "Цикличная");
        add("studio.anim.tip.mode", "Animation playback mode (Once / Hold last frame / Loop)", "Режим анимации (Один раз / Остановка на последнем кадре / Цикличная)");
        add("studio.anim.tip.dbl_row", "Double-click row to create an empty keyframe", "Двойной клик по строке создаёт пустой кадр");
    }

    private static volatile String clientLanguage;

    private Messages() {
    }

    public static void setClientLanguage(String lang) {
        if (lang == null || lang.isBlank()) {
            clientLanguage = null;
        } else {
            clientLanguage = lang.trim().toLowerCase(Locale.ROOT).startsWith("ru") ? "ru" : "en";
        }
    }

    /** Текущий язык: на клиенте — из настроек редактора, на выделенном сервере — из config.toml. */
    public static String language() {
        String cl = clientLanguage;
        if (cl != null && net.minecraftforge.fml.loading.FMLEnvironment.dist.isClient()) {
            return cl;
        }
        return ScriptCraftConfig.language();
    }

    private static void add(String key, String en, String ru) {
        EN.put(key, en);
        RU.put(key, ru);
    }

    private static Map<String, String> table() {
        return "ru".equals(language()) ? RU : EN;
    }

    /** Строка по ключу на текущем языке; цветовые коды &x превращаются в §x. Без префикса — для лога и предметов. */
    public static String get(String key, Object... args) {
        String pattern = table().getOrDefault(key, EN.getOrDefault(key, key));
        String text = args.length == 0 ? pattern : String.format(Locale.ROOT, pattern, args);
        return colorize(text);
    }

    /** &7[&6ScriptCraft&7] — общий заголовок сообщений мода в чат. */
    public static MutableComponent brand() {
        return Component.literal("[").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("ScriptCraft").withStyle(ChatFormatting.GOLD))
                .append(Component.literal("] ").withStyle(ChatFormatting.GRAY));
    }

    /** Цветной текст с заголовком &7[&6ScriptCraft&7], без компонента чата. */
    public static String branded(String colored) {
        return colorize("&7[&6ScriptCraft&7]&r ") + colorize(colored == null ? "" : colored);
    }

    /** Текст всплывающего уведомления. */
    public static String toast(String key, Object... args) {
        return branded(get(key, args));
    }

    /** Сообщение в чат: префикс и текст ключа. */
    public static MutableComponent component(String key, Object... args) {
        return withBrand(get(key, args));
    }

    /** Уже готовый текст (коды & / § / HEX / RGB) с тем же префиксом. */
    public static MutableComponent withBrand(String colored) {
        return brand().append(com.scriptcraft.util.TextFormat.format(colored == null ? "" : colored));
    }

    /** Ошибка скрипта без своего цвета: префикс и красный текст. */
    public static MutableComponent errorLine(String plain) {
        return withBrand("\u00a7c" + plain);
    }

    public static String colorize(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int len = text.length();
        StringBuilder sb = null;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '&' && i + 1 < len) {
                char code = Character.toLowerCase(text.charAt(i + 1));
                if ((code >= '0' && code <= '9') || (code >= 'a' && code <= 'f')
                        || (code >= 'k' && code <= 'o') || code == 'r') {
                    if (sb == null) {
                        sb = new StringBuilder(len);
                        sb.append(text, 0, i);
                    }
                    sb.append('\u00a7').append(code);
                    i++;
                    continue;
                }
            }
            if (sb != null) {
                sb.append(c);
            }
        }
        return sb != null ? sb.toString() : text;
    }

    /** Строки справки для корневой команды {@code root}. */
    public static List<String> helpLines(String root) {
        return List.of(get("help.header"), get("help.reload", root),
                get("help.reload_config", root), get("help.reload_resources", root), get("help.reload_one", root),
                get("help.enable", root), get("help.disable", root), get("help.list", root),
                get("help.ids", root), get("help.give", root), get("help.relight", root), get("help.help", root),
                get("help.aliases"));
    }
}
