/*
 * ScriptCraft Docs v1.1.9 — двуязычный локализатор синтаксиса (<плейсхолдеров>)
 * и содержимого примеров скриптов (комментарии и строки в кавычках) при переключении RU ↔ EN.
 */
(function () {
  "use strict";
  var DOCS = (window.SC_DOCS = window.SC_DOCS || {});

  // 1. Локализация плейсхолдеров внутри <...> в строках синтаксиса (EN → RU)
  var SYNTAX_RU_WORDS = {
    "offline player": "оффлайн-игрок",
    "targeted block": "блок под прицелом",
    "target-entity": "целевая-сущность",
    "scrolling text": "бегущий текст",
    "section title": "заголовок раздела",
    "script line": "строка скрипта",
    "entity_id": "id_сущности",
    "item_id": "id_предмета",
    "sound_id": "id_звука",
    "expression": "выражение",
    "condition": "условие",
    "variable": "переменная",
    "location": "локация",
    "duration": "длительность",
    "delimiter": "разделитель",
    "substring": "подстрока",
    "namespace": "пространство_имён",
    "animations": "анимации",
    "property": "свойство",
    "attacker": "атакующий",
    "listeners": "слушатели",
    "viewers": "зрители",
    "players": "игроки",
    "player": "игрок",
    "entity": "сущность",
    "target": "цель",
    "number": "число",
    "amount": "количество",
    "seconds": "секунд",
    "ticks": "тиков",
    "command1": "команда1",
    "command2": "команда2",
    "command": "команда",
    "function": "Функция",
    "Function": "Функция",
    "action": "действие",
    "element": "элемент",
    "inventory": "инвентарь",
    "texture": "текстура",
    "resource": "ресурс",
    "distance": "дистанция",
    "degrees": "градусы",
    "radius": "радиус",
    "offset": "смещение",
    "reason": "причина",
    "prefix": "префикс",
    "suffix": "суффикс",
    "preset": "пресет",
    "script": "скрипт",
    "string1": "строка1",
    "string2": "строка2",
    "string": "строка",
    "source": "источник",
    "volume": "громкость",
    "pitch": "тон",
    "speed": "скорость",
    "sound": "звук",
    "block": "блок",
    "world": "мир",
    "value2": "значение2",
    "value": "значение",
    "title": "заголовок",
    "label": "надпись",
    "image": "картинка",
    "color": "цвет",
    "style": "стиль",
    "model": "модель",
    "emote": "эмоция",
    "owner": "владелец",
    "point": "точка",
    "group": "группа",
    "start": "начало",
    "end": "конец",
    "text": "текст",
    "name": "имя",
    "item": "предмет",
    "slot": "слот",
    "menu": "меню",
    "list": "список",
    "mode": "режим",
    "type": "тип",
    "part": "часть",
    "path": "путь",
    "bone": "кость",
    "clip": "клип",
    "node": "право",
    "nick": "ник",
    "word": "слово",
    "what": "что",
    "with": "чем",
    "args": "аргументы",
    "arg1": "арг1",
    "arg2": "арг2",
    "arg3": "арг3",
    "val1": "знач1",
    "val2": "знач2",
    "bool": "да/нет",
    "key": "клавиша",
    "tag": "тег",
    "max": "макс",
    "min": "мин",
    "deg": "град",
    "px": "пикс",
    "anim": "анимация",
    "locator": "локатор",
    "particle": "частица"
  };

  var SYNTAX_RU_KEYS = Object.keys(SYNTAX_RU_WORDS).sort(function (a, b) { return b.length - a.length; });

  DOCS.localizeSyntax = function (str, lang) {
    if (lang !== "ru") return String(str || "");
    return String(str || "").replace(/<([^<>]+)>/g, function (full, inner) {
      var out = inner;
      for (var i = 0; i < SYNTAX_RU_KEYS.length; i++) {
        var k = SYNTAX_RU_KEYS[i];
        if (out.indexOf(k) === -1) continue;
        var re = new RegExp("(^|[^A-Za-z0-9_])" + k.replace(/[.*+?^${}()|[\]\\]/g, "\\$&") + "(?=$|[^A-Za-z0-9_])", "g");
        out = out.replace(re, "$1" + SYNTAX_RU_WORDS[k]);
      }
      return "<" + out + ">";
    });
  };

  // 2. Двуязычные фразы и слова для перевода комментариев и строковых литералов примеров (RU → EN)
  var PHRASES_EN = [
    ["Добро пожаловать", "Welcome"],
    ["С возвращением", "Welcome back"],
    ["Ты здесь впервые", "You are here for the first time"],
    ["Стартовый набор выдан", "Starter kit granted"],
    ["Стартовый набор", "Starter kit"],
    ["Выбор режима", "Mode Selection"],
    ["Выбор роли", "Role Selection"],
    ["Выбор карты", "Map Selection"],
    ["Сложность", "Difficulty"],
    ["Здоровье и голод восстановлены", "Health and hunger restored"],
    ["Скорость и ночное зрение", "Speed and night vision"],
    ["Нажмите для", "Click to"],
    ["Нажми для", "Click for"],
    ["Нажать для бонуса", "Click for bonus"],
    ["Или нажмите", "Or press"],
    ["Нет прав", "No permission"],
    ["Недостаточно прав", "Insufficient permissions"],
    ["Недостаточно монет", "Not enough coins"],
    ["Недостаточно золота", "Not enough gold"],
    ["Недостаточно средств", "Insufficient funds"],
    ["Использование:", "Usage:"],
    ["Объявление от", "Announcement from"],
    ["Объявление", "Announcement"],
    ["Выживание", "Survival"],
    ["Творческий", "Creative"],
    ["Приключение", "Adventure"],
    ["Наблюдатель", "Spectator"],
    ["Купить меч", "Buy sword"],
    ["Выдать меч", "Give sword"],
    ["Выдаст", "Grants"],
    ["ИГРА ОКОНЧЕНА", "GAME OVER"],
    ["ЗМЕЙКА АРКАДА", "SNAKE ARCADE"],
    ["ЛИДЕРБОРД ЗМЕЙКИ", "SNAKE LEADERBOARD"],
    ["ЗАЩИТА БАШНЯМИ", "TOWER DEFENSE"],
    ["Морской бой", "Battleship"],
    ["Башня", "Tower"],
    ["Продать", "Sell"],
    ["Улучшить", "Upgrade"],
    ["Построить", "Build"],
    ["Закрыть", "Close"],
    ["Открыть", "Open"],
    ["Играть", "Play"],
    ["Начать", "Start"],
    ["Пауза", "Paused"],
    ["Рестарт", "Restart"],
    ["Заново", "Retry"],
    ["Назад", "Back"],
    ["Далее", "Next"],
    ["Отмена", "Cancel"],
    ["Подтвердить", "Confirm"],
    ["Сохранить", "Save"],
    ["Сбросить", "Reset"],
    ["Включить", "Enable"],
    ["Выключить", "Disable"],
    ["Включено", "Enabled"],
    ["Выключено", "Disabled"],
    ["Включён", "Enabled"],
    ["Выключен", "Disabled"],
    ["Полёт включён", "Flight enabled"],
    ["Полёт выключен", "Flight disabled"],
    ["Обычная надпись с тенью и цветом", "Standard label with shadow and color"],
    ["Кликабельная надпись с тултипом и keep open", "Clickable label with tooltip and keep open"],
    ["Текст с id для обновления через set text of screen", "Text with id for live updates via set text of screen"],
    ["Кнопка с горячей клавишей и без закрытия окна", "Button with hotkey that keeps the screen open"],
    ["Кнопка с функцией и передачей аргументов", "Button calling a function with arguments"],
    ["Кнопка, которая закрывает экран", "Button that closes the screen"],
    ["Кликабельный слот товара в магазине", "Clickable shop item slot"],
    ["Слот с предметом из 1-го слота хотбара игрока", "Slot mirroring the player's 1st hotbar slot"],
    ["Слот с картинкой и слот с текстом", "Image slot and text slot"],
    ["Баннер с указанием размера файла (texture) и размера на экране (size)", "Banner specifying file size (texture) and screen size (size)"],
    ["Кликабельная иконка с оттенком (color #AARRGGBB) и тултипом", "Clickable icon with color tint (#AARRGGBB) and tooltip"],
    ["Привязка к разным углам и краям экрана", "Anchoring to different screen corners and edges"],
    ["Ванильные селекторы с фильтрами", "Vanilla target selectors with filters"],
    ["Индивидуальные действия для каждого игрока в цикле", "Per-player actions inside a loop"],
    ["Позиция 1: все наборы из переменной-списка + бонусный набор для VIP", "Position 1: all kits from list variable + VIP bonus kit"],
    ["Позиция 3: фиксированные режимы + значение из переменной", "Position 3: fixed modes + variable value"],
    ["Автоматический поиск возможных аргументов", "Automatic argument discovery"],
    ["Доступные катсцены:", "Available cutscenes:"],
    ["Команда строго для оффлайн-игроков", "Command strictly for offline players"],
    ["Заметка для оффлайн-игрока", "Note for offline player"],
    ["сохранена!", "saved!"],
    ["Если arg-1 сейчас онлайн — лечим его напрямую!", "If arg-1 is online — heal them directly!"],
    ["Онлайн-игрок", "Online player"],
    ["исцелён!", "healed!"],
    ["Иначе пробуем обработать как оффлайн-игрока", "Otherwise try resolving as an offline player"],
    ["Некорректный ник игрока:", "Invalid player name:"],
    ["оффлайн", "offline"],
    ["онлайн", "online"],
    ["Копируется выключенным", "Copied disabled"],
    ["Перезагрузка:", "Reload:"],
    ["Выключить:", "Disable:"],
    ["Отступ — Tab", "Indentation — Tab"],
    ["Анимации", "Animations"],
    ["Старт!", "Start!"]
  ];

  var WORDS_EN = {
    "и": "and", "в": "in", "во": "in", "на": "on", "с": "with", "со": "with",
    "или": "or", "по": "by", "от": "from", "до": "to", "из": "from", "для": "for",
    "при": "on", "за": "for", "без": "without", "не": "not", "нет": "no", "да": "yes",
    "к": "to", "у": "at", "о": "about", "об": "about", "под": "under", "над": "over",
    "через": "via", "между": "between", "вокруг": "around", "рядом": "near",
    "если": "if", "иначе": "else", "когда": "when", "пока": "while", "каждые": "every",
    "все": "all", "всех": "all", "всем": "all", "каждый": "each", "только": "only",
    "уже": "already", "ещё": "still", "сразу": "immediately", "сейчас": "now",
    "здесь": "here", "там": "there", "тут": "here", "где": "where", "как": "how",
    "ты": "you", "вы": "you", "он": "he", "она": "she", "мы": "we", "они": "they",
    "мой": "my", "твой": "your", "его": "his", "её": "her", "их": "their", "это": "this",
    "игрок": "player", "игрока": "player", "игроку": "player", "игроки": "players", "игроков": "players",
    "сущность": "entity", "сущности": "entity", "моб": "mob", "мобов": "mobs", "враг": "enemy", "врагов": "enemies",
    "босс": "boss", "босса": "boss", "боссов": "bosses", "боссам": "bosses",
    "мир": "world", "мира": "world", "мире": "world", "сервер": "server", "сервера": "server",
    "блок": "block", "блока": "block", "блоки": "blocks", "предмет": "item", "предмета": "item", "предметы": "items",
    "инвентарь": "inventory", "инвентаря": "inventory", "слот": "slot", "слота": "slot", "слоты": "slots",
    "рука": "hand", "руке": "hand", "броня": "armor", "меч": "sword", "лук": "bow", "щит": "shield",
    "зелье": "potion", "эффект": "effect", "эффекты": "effects", "урон": "damage", "урона": "damage",
    "здоровье": "health", "голод": "hunger", "опыт": "xp", "уровень": "level", "ур": "lvl",
    "монет": "coins", "монеты": "coins", "монета": "coin", "золото": "gold", "баланс": "balance",
    "цена": "price", "награда": "reward", "бонус": "bonus", "зарплата": "salary", "магазин": "shop",
    "меню": "menu", "экран": "screen", "экрана": "screen", "окно": "window", "панель": "panel",
    "кнопка": "button", "кнопки": "button", "текст": "text", "надпись": "label", "строка": "row", "строки": "rows",
    "список": "list", "списка": "list", "картинка": "image", "иконка": "icon", "рамка": "border",
    "цвет": "color", "цвета": "color", "тень": "shadow", "шрифт": "font", "размер": "size",
    "позиция": "position", "точка": "point", "центр": "center", "слева": "left", "справа": "right",
    "сверху": "top", "снизу": "bottom", "вверх": "up", "вниз": "down", "влево": "left", "вправо": "right",
    "команда": "command", "команды": "commands", "функция": "function", "функции": "function",
    "событие": "event", "условие": "condition", "цикл": "loop", "таймер": "timer", "задержка": "delay",
    "переменная": "variable", "переменной": "variable", "значение": "value", "ключ": "key", "имя": "name",
    "ник": "nick", "чат": "chat", "сообщение": "message", "ошибка": "error", "успешно": "success",
    "готово": "ready", "готов": "ready", "проверка": "check", "пример": "example", "тест": "test",
    "тест2": "test2", "режим": "mode", "режима": "mode", "карта": "map", "карты": "maps",
    "арена": "arena", "волна": "wave", "волны": "waves", "волн": "waves", "волну": "wave",
    "база": "base", "базе": "base", "башня": "tower", "башни": "tower", "башен": "towers",
    "путь": "path", "радиус": "radius", "радиусе": "radius", "дистанция": "distance", "дальн": "range",
    "скорость": "speed", "время": "time", "сек": "sec", "секунд": "seconds", "тиков": "ticks",
    "счёт": "score", "рекорд": "best", "длина": "length", "место": "place", "топ": "top",
    "лидерборд": "leaderboard", "игра": "game", "игры": "game", "победа": "victory", "поражение": "defeat",
    "старт": "start", "пауза": "pause", "финиш": "finish", "управление": "controls", "режимы": "modes",
    "выбор": "select", "цель": "target", "цели": "target", "целей": "targets", "приоритет": "priority",
    "выстрел": "shot", "взрыв": "blast", "сплеш": "splash", "крит": "crit", "стан": "stun",
    "реген": "regen", "аура": "aura", "замедл": "slow", "уворот": "dodge", "отброс": "knockback",
    "казнь": "execute", "ожог": "burn", "лёд": "ice", "крио": "cryo", "тесла": "tesla",
    "аркан": "arcane", "мортира": "mortar", "баллиста": "ballista", "рейлган": "railgun",
    "обелиск": "obelisk", "реактор": "reactor", "шпиль": "spire", "маяк": "beacon", "радар": "radar",
    "флот": "fleet", "корабль": "ship", "бой": "battle", "морской": "naval", "боевой": "combat",
    "курсор": "cursor", "курсора": "cursor", "клик": "click", "лкм": "LMB", "пкм": "RMB",
    "нажми": "click", "нажмите": "click", "вход": "join", "выход": "quit", "зашёл": "joined", "вышел": "left",
    "смерть": "death", "смерти": "death", "спавн": "spawn", "телепорт": "teleport", "полёт": "flight",
    "описание": "description", "подсказка": "tooltip", "инструмент": "tool", "инструмента": "tool",
    "запрет": "blocked", "нельзя": "cannot", "доступно": "available", "закрыто": "locked",
    "открыто": "open", "новый": "new", "старый": "old", "быстрый": "fast", "сильный": "strong",
    "слабый": "weak", "макс": "max", "мин": "min", "авто": "auto", "кооп": "coop", "бесконечный": "endless",
    "первый": "first", "второй": "second", "третий": "third", "след": "next", "следующей": "next",
    "последний": "last", "случайный": "random", "обычный": "normal", "редкий": "rare", "легендарный": "legendary",
    "алмаз": "diamond", "алмазы": "diamonds", "рубин": "ruby", "рубиновый": "ruby", "слиток": "ingot",
    "хлеб": "bread", "яблоко": "apple", "зелёный": "green", "красный": "red", "синий": "blue",
    "жёлтый": "yellow", "белый": "white", "чёрный": "black", "серый": "gray", "золотой": "gold",
    "привет": "hello", "пока": "bye", "спасибо": "thanks", "сегодня": "today", "вчера": "yesterday",
    "завтра": "tomorrow", "данные": "data", "файл": "file", "папка": "folder", "скрипт": "script",
    "скрипта": "script", "скрипты": "scripts", "настройки": "settings", "конфиг": "config",
    "ветка": "branch", "долина": "valley", "нексус": "nexus", "шторм": "storm", "палач": "executioner",
    "пандемия": "pandemic", "сингулярность": "singularity", "сверхпроводник": "superconductor",
    "напалм": "napalm", "кластер": "cluster", "стужа": "frost", "хрупкий": "brittle", "шквал": "barrage",
    "пронзатель": "piercer", "гаусс": "gauss", "био": "bio", "плазмо": "plasma", "мега": "mega",
    "чумной": "plague", "страж": "guardian", "двор": "mint", "монетный": "mint", "кд": "CD", "м": "m",
    "бафф": "Buff", "набор": "kit", "звук": "sound", "частицы": "particles", "анимация": "animation",
    "модель": "model", "скин": "skin", "камера": "camera", "катсцена": "cutscene", "вектор": "vector",
    "удар": "hit", "выдан": "given", "выдано": "given", "удалён": "removed", "добавлен": "added",
    "изменён": "updated", "найден": "found", "пусто": "empty", "ничего": "nothing"
  };

  var TRANSLIT = {
    "а": "a", "б": "b", "в": "v", "г": "g", "д": "d", "е": "e", "ё": "e", "ж": "zh",
    "з": "z", "и": "i", "й": "y", "к": "k", "л": "l", "м": "m", "н": "n", "о": "o",
    "п": "p", "р": "r", "с": "s", "т": "t", "у": "u", "ф": "f", "х": "kh", "ц": "ts",
    "ч": "ch", "ш": "sh", "щ": "shch", "ъ": "", "ы": "y", "ь": "", "э": "e", "ю": "yu", "я": "ya"
  };

  function matchCase(src, dst) {
    if (!src || !dst) return dst;
    if (src === src.toUpperCase() && src !== src.toLowerCase()) return dst.toUpperCase();
    if (src[0] === src[0].toUpperCase() && src[0] !== src[0].toLowerCase()) {
      return dst[0].toUpperCase() + dst.slice(1);
    }
    return dst;
  }

  function translitWord(w) {
    var out = "";
    for (var i = 0; i < w.length; i++) {
      var ch = w[i];
      var low = ch.toLowerCase();
      var tr = TRANSLIT[low];
      if (tr === undefined) out += ch;
      else out += (ch !== low && tr) ? (tr[0].toUpperCase() + tr.slice(1)) : tr;
    }
    return out;
  }

  function translateRuTextToEn(text) {
    if (!/[А-Яа-яЁё]/.test(text)) return text;
    var out = text;
    for (var i = 0; i < PHRASES_EN.length; i++) {
      var from = PHRASES_EN[i][0];
      if (out.indexOf(from) >= 0) {
        out = out.split(from).join(PHRASES_EN[i][1]);
      }
    }
    if (!/[А-Яа-яЁё]/.test(out)) return out;
    // Переводим слова, не трогая плейсхолдеры %...% и переменные {...}, если внутри нет кириллицы
    var parts = out.split(/(%[^%\s]+%|\{[^}\s]+\})/);
    for (var p = 0; p < parts.length; p++) {
      if (p % 2 === 1 && !/[А-Яа-яЁё]/.test(parts[p])) continue;
      parts[p] = parts[p].replace(/[А-Яа-яЁё]+/g, function (w) {
        var low = w.toLowerCase();
        var mapped = WORDS_EN[low];
        if (mapped) return matchCase(w, mapped);
        return translitWord(w);
      });
    }
    return parts.join("");
  }

  DOCS.localizeCode = function (code, lang) {
    if (code && typeof code === "object") {
      return String(code[lang] || code.ru || code.en || "");
    }
    var src = String(code || "");
    if (lang !== "en" || !/[А-Яа-яЁё]/.test(src)) return src;
    return src.split(/\r?\n/).map(function (line) {
      if (!/[А-Яа-яЁё]/.test(line)) return line;
      if (/^\s*#/.test(line)) {
        return line.replace(/^(\s*#\s*)(.*)$/, function (_, pre, body) {
          return pre + translateRuTextToEn(body);
        });
      }
      // Строки вида "key: value" в options: (без кавычек)
      if (/^\s+[a-zA-Z0-9_-]+:\s+/.test(line) && line.indexOf('"') === -1) {
        return line.replace(/^(\s+[a-zA-Z0-9_-]+:\s+)(.*)$/, function (_, pre, val) {
          return pre + translateRuTextToEn(val);
        });
      }
      // Переводим строковые литералы в кавычках, хвостовые комментарии # ... и любые оставшиеся кириллические слова
      var res = "", i = 0, n = line.length;
      while (i < n) {
        var ch = line[i];
        if (ch === '"') {
          var j = i + 1;
          while (j < n && (line[j] !== '"' || line[j - 1] === "\\")) j++;
          var inner = line.slice(i + 1, j);
          res += '"' + translateRuTextToEn(inner) + (j < n ? '"' : "");
          i = j + 1;
        } else if (ch === "#") {
          res += "#" + translateRuTextToEn(line.slice(i + 1));
          break;
        } else {
          res += ch;
          i++;
        }
      }
      return /[А-Яа-яЁё]/.test(res) ? translateRuTextToEn(res) : res;
    }).join("\n");
  };
})();
