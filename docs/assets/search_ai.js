/*
 * ScriptCraft Docs v1.3.2 — Построчный многословный поиск v3 + Умный ИИ-синтезатор в подсказках поиска.
 *
 * 1) SC.Search v3:
 *    - НЕ удаляет ключевые слова синтаксиса (on, to, of, in, at, set, add, is, not, for, with, by)!
 *    - Построчное индексирование всех вариантов syntax[] и строк примеров example: при вводе с пробелами
 *      ("set cape", "on left click air", "give player effect", "выдать эффект", "set b") находит и выводит
 *      именно те строчки синтаксиса и кода, где слова идут подряд или вместе на одной строке!
 *    - Двухпроходное ранжирование (Pass 1: точное совпадение всех ключевых понятий без мусора; Pass 2: мягкий фоллбэк).
 *
 * 2) SC.AI v3 (Встроенная нейросеть / композиционный генератор .sc без отдельной кнопки в шапке):
 *    - Появляется прямо как живое предложение в выпадающей подсказке под строкой поиска после ввода текста!
 *    - Полноценный парсер намерений (триггеры, 41 событие, команды, аргументы, предметы/мобы/эффекты RU↔EN,
 *      условия, кулдауны, цены, координаты, GUI, HUD, define block/item/entity/skin) + память контекста диалога!
 */
(function () {
  "use strict";
  var SC = (window.SC = window.SC || {});
  var DOCS = (window.SC_DOCS = window.SC_DOCS || {});

  function norm(s) {
    return String(s || "").toLowerCase().replace(/ё/g, "е");
  }

  // Только разговорные вопросительные слова помечаются как необязательные (НИКОГДА не удаляем on, to, of, in, set, is и т.д.!)
  var SOFT_QUESTION_WORDS = new Set([
    "как", "какой", "какая", "какие", "каком", "где", "почему", "зачем", "чтобы", "чтоб",
    "пожалуйста", "подскажи", "подскажите", "помоги", "помогите", "покажи", "расскажи",
    "сделай", "сделать", "создай", "создать", "напиши", "написать", "добавь", "добавить",
    "можно", "нужно", "надо", "ли", "мне", "нам", "это", "этот", "эта", "эти",
    "how", "why", "please", "help", "tell", "explain", "could", "would", "can"
  ]);

  var RU_ENDINGS = [
    "ировать", "оваться", "еваться", "аться", "яться", "иться", "уться", "ться",
    "иями", "ями", "ами", "ого", "его", "ому", "ему", "ыми", "ими", "овать", "евать",
    "ешь", "ете", "ают", "яют", "ишь", "ите", "уют", "юют", "вший", "вшая", "вшее",
    "ать", "ять", "ить", "еть", "уть", "ия", "ие", "ий", "ый", "ой", "ая", "яя", "ое", "ее", "ые",
    "ов", "ев", "ей", "ам", "ям", "ах", "ях", "ом", "ем", "ую", "юю", "ость", "ости",
    "а", "я", "о", "е", "ы", "и", "у", "ю", "ь"
  ];

  var EN_ENDINGS = [
    "ations", "ation", "ments", "ment", "ingly", "edly", "ness", "able", "ible",
    "ings", "ing", "ies", "ied", "ers", "er", "ed", "es", "ly", "s"
  ];

  function stem(word) {
    var w = norm(word);
    if (w.length <= 3) return w;
    var i, end;
    if (/[а-я]/.test(w)) {
      for (i = 0; i < RU_ENDINGS.length; i++) {
        end = RU_ENDINGS[i];
        if (w.length - end.length >= 3 && w.slice(-end.length) === end) {
          return w.slice(0, -end.length);
        }
      }
      return w;
    }
    for (i = 0; i < EN_ENDINGS.length; i++) {
      end = EN_ENDINGS[i];
      if (w.length - end.length >= 3 && w.slice(-end.length) === end) {
        if (end === "ies" || end === "ied") return w.slice(0, -3) + "y";
        return w.slice(0, -end.length);
      }
    }
    return w;
  }

  // Кластеры синонимов ScriptCraft / Minecraft (RU <-> EN)
  var SYNONYM_CLUSTERS = [
    ["лкм", "левый", "клик", "удар", "ударить", "атака", "взмах", "left", "leftclick", "click", "attack", "hit", "swing"],
    ["пкм", "правый", "нажать", "нажатие", "взаимодействие", "зажать", "удержание", "right", "rightclick", "interact", "using", "hold"],
    ["воздух", "пустота", "air", "empty"],
    ["приключение", "адвенчур", "гм", "гм2", "выживание", "креатив", "творческий", "наблюдатель", "спектатор", "режим", "adventure", "survival", "creative", "spectator", "gamemode"],
    ["приоритет", "замена", "заменить", "перехват", "переопределить", "ванильная", "ванильный", "чужая", "priority", "override", "replace", "commandoverridepriority", "vanilla"],
    ["команда", "команды", "алиас", "аргумент", "таб", "автодополнение", "подсказки", "command", "aliases", "arg", "args", "tab", "complete", "completions"],
    ["скин", "скины", "одежда", "костюм", "форма", "плащ", "элитры", "стив", "алекс", "прозрачный", "свечение", "слой", "слои", "skin", "skins", "layer", "layers", "cape", "steve", "alex", "slim", "wide", "translucent", "glow"],
    ["гуи", "меню", "экран", "окно", "интерфейс", "магазин", "кнопка", "слот", "список", "поле", "ввод", "ползунок", "тумблер", "gui", "screen", "menu", "button", "slot", "list", "input", "slider", "toggle"],
    ["хад", "оверлей", "полоска", "бар", "здоровье", "хп", "прицел", "хитмаркер", "виньетка", "вейпоинт", "метка", "маркер", "hud", "overlay", "bar", "crosshair", "hitmarker", "vignette", "waypoint", "anchor"],
    ["моб", "мобы", "босс", "сущность", "энтити", "модель", "моделька", "блокбенч", "гекколиб", "турель", "яйцо", "призыв", "mob", "boss", "entity", "entities", "geo", "geckolib", "blockbench", "turret", "spawn_egg", "summon"],
    ["нпс", "житель", "бот", "торговец", "персонаж", "манекен", "диалог", "npc", "npcs", "fake"],
    ["анимация", "анимации", "эмоция", "эмоции", "плавно", "появление", "вылет", "длительность", "animation", "animate", "emote", "playeranimator", "enter_anim", "hover_anim", "idle_anim", "easing"],
    ["выдать", "дать", "выдача", "получить", "give"],
    ["предмет", "вещь", "оружие", "меч", "броня", "шлем", "нагрудник", "поножи", "ботинки", "item", "weapon", "armor", "helmet", "chestplate", "leggings", "boots"],
    ["еда", "напиток", "зелье", "съесть", "выпить", "food", "drink", "potion", "consume"],
    ["вкладка", "категория", "таба", "креативменю", "tab", "creative"],
    ["блок", "блоки", "плита", "ступеньки", "лестница", "забор", "стена", "дверь", "люк", "поворот", "свет", "поставить", "сломать", "block", "slab", "stairs", "fence", "wall", "door", "trapdoor", "facing", "light", "place", "break"],
    ["хитбокс", "коллизия", "границы", "размер", "твердый", "hitbox", "auto_hitbox", "collision", "shape"],
    ["камера", "катсцена", "пролет", "тряска", "зум", "затемнение", "вспышка", "camera", "cutscene", "shake", "fov", "fade", "flash"],
    ["поводок", "веревка", "цепь", "наручники", "привязать", "отвязать", "leash", "unleash"],
    ["аттач", "проп", "аксессуар", "рюкзак", "крылья", "кость", "prop", "attach", "detach", "bone"],
    ["звук", "звуки", "музыка", "аудио", "огг", "громкость", "тон", "sound", "ogg", "audio", "volume", "pitch"],
    ["частицы", "партиклы", "луч", "круг", "эффект", "зелье", "particle", "particles", "ring", "effect"],
    ["переменная", "переменные", "список", "массив", "сохранение", "временная", "установить", "задать", "variable", "variables", "set", "add", "delete", "list"],
    ["таймер", "задержка", "пауза", "подождать", "ждать", "цикл", "секунда", "тик", "кулдаун", "кд", "откат", "wait", "every", "loop", "while", "seconds", "ticks"],
    ["урон", "дамаг", "смерть", "убийство", "лечение", "хил", "голод", "опыт", "damage", "hurt", "death", "kill", "heal", "feed", "xp"],
    ["телепорт", "тп", "локация", "координаты", "мир", "измерение", "вектор", "толчок", "рывок", "teleport", "tp", "location", "world", "vector", "push"],
    ["студия", "редактор", "проводник", "замок", "блокировка", "доступ", "профайлер", "журнал", "история", "studio", "lock", "liveedit", "profiler", "journal", "history"],
    ["конфиг", "настройки", "ресурсы", "ресурспак", "кэш", "config", "toml", "resources", "sync"],
    ["нбт", "тег", "теги", "зачарование", "лор", "описание", "nbt", "tag", "lore", "enchant"],
    ["скорборд", "таблица", "боссбар", "титул", "экшенбар", "чат", "сообщение", "тост", "scoreboard", "bossbar", "title", "subtitle", "action", "toast", "send", "broadcast"],
    ["права", "пермишен", "оп", "оператор", "группа", "лакпермс", "permission", "op", "luckperms", "group"],
    ["отмена", "отменить", "запретить", "нельзя", "cancel", "stop"],
    ["вход", "заход", "выход", "прыжок", "присед", "шифт", "бег", "join", "quit", "jump", "sneak", "sprint"],
    ["мировой", "терминал", "стенд", "поверхность", "world", "screen", "surface", "3d"],
    ["рейкаст", "луч", "хитскан", "хэдшот", "хедшот", "голова", "выстрел", "пуля", "raycast", "hitscan", "headshot", "ray_bone"],
    ["машина", "транспорт", "автомобиль", "руль", "вождение", "сиденье", "стул", "сесть", "верхом", "vehicle", "drive", "steer", "ride", "mount", "dismount"],
    ["масштаб", "размер", "рост", "лилипут", "гигант", "визуал", "дальность", "гравитация", "невесомость", "шаг", "scale", "visual", "hitbox", "reach", "gravity", "step"],
    ["схематика", "постройка", "вставить", "заливка", "заполнить", "заменить", "инстанс", "schematic", "paste", "save", "fill", "replacing", "hollow"],
    ["рецепт", "крафт", "верстак", "печь", "переплавка", "камнерез", "recipe", "shaped", "shapeless", "smelting", "stonecutting"],
    ["хранилище", "сундук", "сейф", "локальная", "вызов", "inventory", "data", "local"]
  ];

  var SYN_MAP = {};
  SYNONYM_CLUSTERS.forEach(function (group) {
    var stems = [];
    group.forEach(function (w) {
      var st = stem(w);
      if (st && stems.indexOf(st) < 0) stems.push(st);
    });
    group.forEach(function (w) {
      var k1 = norm(w), k2 = stem(w);
      if (!SYN_MAP[k1]) SYN_MAP[k1] = [];
      if (!SYN_MAP[k2]) SYN_MAP[k2] = [];
      stems.forEach(function (s) {
        if (SYN_MAP[k1].indexOf(s) < 0) SYN_MAP[k1].push(s);
        if (SYN_MAP[k2].indexOf(s) < 0) SYN_MAP[k2].push(s);
      });
    });
  });

  function tokenizeWords(text) {
    return norm(text)
      .replace(/[`"'«»()\[\]{}<>,.;:!?|\\+*=~^]+/g, " ")
      .split(/\s+/)
      .filter(Boolean);
  }

  function parseQuery(rawQuery) {
    var rawClean = norm(rawQuery).replace(/\s+/g, " ").trim();
    if (!rawClean) {
      return { raw: "", phrase: "", tokens: [], required: [], concepts: [], allTerms: [], isQuestion: false };
    }
    var isQ = rawClean.indexOf("?") >= 0 ||
      /^(как|почему|зачем|можно|где|сделай|создай|напиши|помоги|подскажи|что такое|how|why|can|where|write|make|create|build)\b/.test(rawClean);

    var rawParts = tokenizeWords(rawClean);
    var concepts = [];
    rawParts.forEach(function (w, idx) {
      var cleanW = w.replace(/^\/+/, "") || w;
      var isLast = idx === rawParts.length - 1;
      // Сохраняем даже 1-буквенный последний токен при вводе через пробел ("set b", "on l")!
      if (cleanW.length === 1 && !isLast && rawParts.length > 1 && !/^[0-9a-z]$/.test(cleanW)) return;
      var optional = SOFT_QUESTION_WORDS.has(cleanW) && rawParts.length > 1;
      var st = stem(cleanW);
      var syns = (SYN_MAP[cleanW] || SYN_MAP[st] || []).slice(0, 14);
      concepts.push({
        raw: cleanW,
        orig: w,
        stem: st,
        syns: syns,
        optional: optional,
        isPrefixHint: isLast && cleanW.length <= 2
      });
    });

    var required = concepts.filter(function (c) { return !c.optional; });
    if (!required.length) required = concepts.slice();

    var phrase = required.map(function (c) { return c.raw; }).join(" ");
    var allTerms = [];
    required.forEach(function (c) {
      if (allTerms.indexOf(c.raw) < 0) allTerms.push(c.raw);
      if (c.stem.length >= 3 && allTerms.indexOf(c.stem) < 0) allTerms.push(c.stem);
    });

    return {
      raw: rawClean,
      phrase: phrase,
      tokens: required.map(function (c) { return c.raw; }),
      required: required,
      concepts: concepts,
      allTerms: allTerms,
      isQuestion: isQ || rawParts.length >= 4
    };
  }

  function withinEditDistance(a, b, maxDist) {
    var la = a.length, lb = b.length;
    if (Math.abs(la - lb) > maxDist) return false;
    var prev = new Array(lb + 1), curr = new Array(lb + 1);
    for (var j = 0; j <= lb; j++) prev[j] = j;
    for (var i = 1; i <= la; i++) {
      curr[0] = i;
      var rowMin = i;
      for (j = 1; j <= lb; j++) {
        var cost = a.charCodeAt(i - 1) === b.charCodeAt(j - 1) ? 0 : 1;
        var v = Math.min(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost);
        curr[j] = v;
        if (v < rowMin) rowMin = v;
      }
      if (rowMin > maxDist) return false;
      var t = prev; prev = curr; curr = t;
    }
    return prev[lb] <= maxDist;
  }

  // Проверяет, идут ли все токены запроса ПО ПОРЯДКУ на одной строке (включая префиксы слов: "set sk" -> "set skin of...")
  function matchOrderedOnLine(lineNorm, lineWords, reqConcepts) {
    if (!reqConcepts.length) return 0;
    var pos = 0;
    var exactAll = true;
    for (var i = 0; i < reqConcepts.length; i++) {
      var c = reqConcepts[i];
      var found = -1;
      for (var wIdx = pos; wIdx < lineWords.length; wIdx++) {
        var lw = lineWords[wIdx];
        if (lw === c.raw || (c.stem.length >= 3 && lw.indexOf(c.stem) === 0) || lw.indexOf(c.raw) === 0) {
          found = wIdx;
          if (lw !== c.raw) exactAll = false;
          break;
        }
      }
      if (found < 0) return 0;
      pos = found + 1;
    }
    // Чем плотнее слова друг к другу и чем ближе к началу строки — тем выше балл!
    var startsBoost = (lineWords[0] && lineWords[0].indexOf(reqConcepts[0].raw) === 0) ? 28 : 0;
    return (exactAll ? 95 : 76) + startsBoost;
  }

  // Проверяет, присутствуют ли все токены/основы/синонимы на ОДНОЙ И ТОЙ ЖЕ строке (в любом порядке)
  function matchSameLine(lineWords, reqConcepts) {
    if (reqConcepts.length < 2) return 0;
    for (var i = 0; i < reqConcepts.length; i++) {
      var c = reqConcepts[i];
      var ok = false;
      for (var j = 0; j < lineWords.length; j++) {
        var lw = lineWords[j];
        if (lw === c.raw || lw.indexOf(c.raw) === 0 || (c.stem.length >= 3 && lw.indexOf(c.stem) === 0)) {
          ok = true; break;
        }
        if (c.syns.length) {
          for (var s = 0; s < c.syns.length; s++) {
            if (c.syns[s].length >= 3 && lw.indexOf(c.syns[s]) === 0) { ok = true; break; }
          }
          if (ok) break;
        }
      }
      if (!ok) return 0;
    }
    return 58;
  }

  var INDEX_READY = false;
  var ENTRY_INDEX = [];
  var EXAMPLE_INDEX = [];
  var CAT_MAP = {};

  function ensureIndex() {
    if (INDEX_READY || !DOCS.syntax || !DOCS.syntax.entries) return;
    INDEX_READY = true;
    (DOCS.syntax.categories || []).forEach(function (c, idx) {
      c.order = idx;
      CAT_MAP[c.id] = c;
    });

    DOCS.syntax.entries.forEach(function (e, idx) {
      e.order = idx;
      var cat = CAT_MAP[e.category] || { ru: "", en: "" };

      // Построчный индекс всех вариантов syntax[] (и отдельных строк многострочных define-блоков)
      var synLines = [];
      e.syntax.forEach(function (rawSyn) {
        var ruSyn = DOCS.localizeSyntax ? DOCS.localizeSyntax(rawSyn, "ru") : rawSyn;
        var enParts = String(rawSyn).split("\n");
        var ruParts = String(ruSyn).split("\n");
        // Целиком запись синтаксиса
        var combNorm = norm(rawSyn + " " + ruSyn);
        synLines.push({
          en: rawSyn,
          ru: ruSyn,
          norm: combNorm,
          words: tokenizeWords(combNorm),
          isFull: true
        });
        // Если многострочный блок (define block / entity / skin) — индексируем и каждую отдельную опцию!
        if (enParts.length > 1) {
          for (var k = 0; k < enParts.length; k++) {
            var ep = enParts[k].trim();
            var rp = (ruParts[k] || ep).trim();
            if (!ep) continue;
            var ln = norm(ep + " " + rp);
            synLines.push({
              en: ep,
              ru: rp,
              norm: ln,
              words: tokenizeWords(ln),
              isFull: false
            });
          }
        }
      });

      var exRu = typeof e.example === "string" ? e.example : ((e.example && e.example.ru) || "");
      var exEn = DOCS.localizeCode ? DOCS.localizeCode(e.example, "en") : ((e.example && e.example.en) || "");
      var exLines = [];
      var ruExArr = String(exRu).split(/\r?\n/);
      var enExArr = String(exEn).split(/\r?\n/);
      var maxEx = Math.max(ruExArr.length, enExArr.length);
      for (var li = 0; li < maxEx; li++) {
        var rLine = (ruExArr[li] || "").trim();
        var eLine = (enExArr[li] || "").trim();
        if (!rLine && !eLine) continue;
        if (rLine.indexOf("#") === 0 && eLine.indexOf("#") === 0) continue;
        var combEx = norm(rLine + " " + eLine);
        exLines.push({
          ru: rLine || eLine,
          en: eLine || rLine,
          norm: combEx,
          words: tokenizeWords(combEx)
        });
      }

      var nameNorm = norm([e.id.replace(/-/g, " "), e.name.ru, e.name.en].join(" "));
      var nameWords = tokenizeWords(nameNorm);
      var catNorm = norm(cat.ru + " " + cat.en);
      var descNorm = norm(e.desc.ru + " " + e.desc.en);
      var descWords = tokenizeWords(descNorm);

      var wordWeights = {};
      var prefixPool = [];
      function indexTokens(words, weight) {
        for (var i = 0; i < words.length; i++) {
          var w = words[i];
          var st = stem(w);
          if (!wordWeights[w] || wordWeights[w] < weight) wordWeights[w] = weight;
          if (st.length >= 2 && (!wordWeights[st] || wordWeights[st] < weight)) wordWeights[st] = weight;
        }
      }
      indexTokens(nameWords, 20);
      synLines.forEach(function (sl) { indexTokens(sl.words, 16); });
      indexTokens(tokenizeWords(catNorm), 8);
      indexTokens(descWords, 6);
      exLines.forEach(function (el) { indexTokens(el.words, 3.5); });

      prefixPool = Object.keys(wordWeights).filter(function (k) { return k.length >= 2; });

      ENTRY_INDEX.push({
        entry: e,
        nameNorm: nameNorm,
        nameWords: nameWords,
        synLines: synLines,
        exLines: exLines,
        descNorm: descNorm,
        wordWeights: wordWeights,
        prefixPool: prefixPool
      });
    });

    var rawEx = Array.isArray(DOCS.examples) ? DOCS.examples : ((DOCS.examples && DOCS.examples.items) || []);
    rawEx.forEach(function (x, idx) {
      var blocksText = (x.blocks || []).map(function (b) {
        var r = typeof b.code === "string" ? b.code : ((b.code && b.code.ru) || "");
        var en = DOCS.localizeCode ? DOCS.localizeCode(b.code, "en") : "";
        return (b.title ? b.title.ru + " " + b.title.en : "") + "\n" + r + "\n" + en;
      }).join("\n");
      var titleNorm = norm([x.id.replace(/-/g, " "), x.title.ru, x.title.en].join(" "));
      var introNorm = norm([x.intro.ru, x.intro.en, ((x.notes && x.notes.ru) || []).join(" "), ((x.notes && x.notes.en) || []).join(" ")].join(" "));
      var ww = {};
      function addW(ws, wt) {
        ws.forEach(function (w) {
          var st = stem(w);
          if (!ww[w] || ww[w] < wt) ww[w] = wt;
          if (st.length >= 2 && (!ww[st] || ww[st] < wt)) ww[st] = wt;
        });
      }
      addW(tokenizeWords(titleNorm), 20);
      addW(tokenizeWords(introNorm), 8);
      addW(tokenizeWords(blocksText), 3.5);
      EXAMPLE_INDEX.push({
        ex: x,
        order: idx,
        titleNorm: titleNorm,
        titleWords: tokenizeWords(titleNorm),
        introNorm: introNorm,
        codeLines: blocksText.split(/\r?\n/).map(function (l) { return norm(l.trim()); }).filter(Boolean),
        wordWeights: ww,
        prefixPool: Object.keys(ww).filter(function (k) { return k.length >= 2; })
      });
    });
  }

  function matchSingleConcept(doc, c) {
    var best = 0;
    // 1. Точное совпадение слова или стемма
    if (doc.wordWeights[c.raw]) best = Math.max(best, doc.wordWeights[c.raw] * 1.2);
    if (c.stem.length >= 3 && doc.wordWeights[c.stem]) best = Math.max(best, doc.wordWeights[c.stem]);

    // 2. Префиксное совпадение (особенно важно при вводе через пробел: "set b", "play an", "on le")
    if (best < 15) {
      for (var p = 0; p < doc.prefixPool.length; p++) {
        var pw = doc.prefixPool[p];
        if (pw.indexOf(c.raw) === 0 || (c.stem.length >= 3 && pw.indexOf(c.stem) === 0)) {
          var wt = doc.wordWeights[pw] || 4;
          var ratio = c.raw.length === 1 ? 0.65 : 0.88;
          if (wt * ratio > best) best = wt * ratio;
        }
      }
    }

    // 3. Синонимы ScriptCraft (RU <-> EN)
    if (best < 9 && c.syns.length && !c.isPrefixHint) {
      for (var s = 0; s < c.syns.length; s++) {
        var syn = c.syns[s];
        var sw = doc.wordWeights[syn];
        if (sw && sw * 0.72 > best) best = sw * 0.72;
      }
    }

    // 4. Защита от опечаток (Левенштейн <= 1..2 для слов >= 4 символов)
    if (best === 0 && c.raw.length >= 4) {
      var maxD = c.raw.length >= 7 ? 2 : 1;
      for (var v = 0; v < doc.prefixPool.length; v++) {
        var vw = doc.prefixPool[v];
        if (vw.length >= 4 && withinEditDistance(c.raw, vw, maxD)) {
          best = Math.max(best, (doc.wordWeights[vw] || 4) * 0.58);
          if (best >= 8) break;
        }
      }
    }
    return best;
  }

  function scoreEntryDoc(doc, pq) {
    var req = pq.required;
    if (!req.length) return { score: 1, fullMatch: true };

    var conceptScore = 0;
    var matchedReq = 0;
    for (var i = 0; i < req.length; i++) {
      var m = matchSingleConcept(doc, req[i]);
      if (m > 0) {
        matchedReq++;
        conceptScore += m;
      }
    }
    if (matchedReq === 0) return { score: 0, fullMatch: false };

    var lineBonus = 0;
    // Построчный бонус для многословных запросов (с пробелами!) и однословных заголовков
    if (pq.phrase.length >= 2) {
      if (doc.nameNorm.indexOf(pq.phrase) >= 0) {
        lineBonus = Math.max(lineBonus, doc.nameNorm.indexOf(pq.phrase) === 0 ? 175 : 145);
      }
      var ordName = matchOrderedOnLine(doc.nameNorm, doc.nameWords, req);
      if (ordName > 0) lineBonus = Math.max(lineBonus, ordName + 15);
      else {
        var sameName = matchSameLine(doc.nameWords, req);
        if (sameName > 0) lineBonus = Math.max(lineBonus, sameName + 12);
      }

      for (var sIdx = 0; sIdx < doc.synLines.length; sIdx++) {
        var sl = doc.synLines[sIdx];
        if (sl.norm.indexOf(pq.phrase) >= 0) {
          lineBonus = Math.max(lineBonus, sl.norm.indexOf(pq.phrase) === 0 ? 170 : 140);
          break;
        }
        var ordSyn = matchOrderedOnLine(sl.norm, sl.words, req);
        if (ordSyn > lineBonus) lineBonus = ordSyn;
        else if (lineBonus < 65) {
          var sameSyn = matchSameLine(sl.words, req);
          if (sameSyn > lineBonus) lineBonus = sameSyn;
        }
      }

      if (lineBonus < 90) {
        for (var eIdx = 0; eIdx < doc.exLines.length; eIdx++) {
          var el = doc.exLines[eIdx];
          if (el.norm.indexOf(pq.phrase) >= 0) {
            lineBonus = Math.max(lineBonus, 85);
            break;
          }
          var ordEx = matchOrderedOnLine(el.norm, el.words, req);
          if (ordEx > 0) lineBonus = Math.max(lineBonus, Math.round(ordEx * 0.65));
        }
      }

      if (lineBonus === 0 && doc.descNorm.indexOf(pq.phrase) >= 0) {
        lineBonus = 48;
      }
    }

    var fullMatch = matchedReq === req.length;
    var cov = matchedReq / req.length;
    var total = (conceptScore + lineBonus) * (fullMatch ? 1.35 : (0.32 * cov * cov));
    return { score: total, fullMatch: fullMatch, lineBonus: lineBonus, matchedReq: matchedReq };
  }

  // Находит лучшие совпавшие строчки синтаксиса внутри карточки (чтобы при поиске "set cape" показывалась именно строка "set cape ...", а не только 1-я строка!)
  function matchedSyntaxLines(entry, rawQuery, maxLines) {
    maxLines = maxLines || 2;
    var pq = typeof rawQuery === "string" ? parseQuery(rawQuery) : rawQuery;
    if (!pq || !pq.required.length) {
      return [SC.localizeSyntax(entry.syntax[0])];
    }
    var candidates = [];
    entry.syntax.forEach(function (rawSyn, idx) {
      var loc = SC.localizeSyntax(rawSyn);
      var subEn = String(rawSyn).split("\n");
      var subLoc = String(loc).split("\n");
      if (subEn.length > 3) {
        // Для больших define-блоков показываем заголовок + совпавшие строки свойств!
        var matchedProps = [];
        for (var k = 1; k < subEn.length; k++) {
          var combProp = norm(subEn[k] + " " + (subLoc[k] || ""));
          var pw = tokenizeWords(combProp);
          var ps = combProp.indexOf(pq.phrase) >= 0 ? 100 : (matchOrderedOnLine(combProp, pw, pq.required) || matchSameLine(pw, pq.required));
          if (!ps) {
            pq.required.forEach(function (c) {
              if (combProp.indexOf(c.raw) >= 0 || (c.stem.length >= 3 && combProp.indexOf(c.stem) >= 0)) ps += 15;
            });
          }
          if (ps > 0) matchedProps.push({ text: (subLoc[k] || subEn[k]).trim(), s: ps });
        }
        matchedProps.sort(function (a, b) { return b.s - a.s; });
        var preview = subLoc[0] + (matchedProps.length ? "   " + matchedProps.slice(0, 2).map(function (m) { return m.text; }).join(" · ") : "");
        candidates.push({ text: preview, s: matchedProps.length ? matchedProps[0].s + 20 : (idx === 0 ? 1 : 0), idx: idx });
        return;
      }
      var comb = norm(rawSyn + " " + loc);
      var words = tokenizeWords(comb);
      var s = 0;
      if (comb.indexOf(pq.phrase) >= 0) s += 130;
      s += matchOrderedOnLine(comb, words, pq.required);
      s += matchSameLine(words, pq.required);
      pq.required.forEach(function (c) {
        if (comb.indexOf(c.raw) >= 0) s += 18;
        else if (c.stem.length >= 3 && comb.indexOf(c.stem) >= 0) s += 12;
        else {
          for (var z = 0; z < c.syns.length; z++) {
            if (c.syns[z].length >= 3 && comb.indexOf(c.syns[z]) >= 0) { s += 7; break; }
          }
        }
      });
      candidates.push({ text: loc, s: s, idx: idx });
    });
    candidates.sort(function (a, b) { return b.s - a.s || a.idx - b.idx; });
    var chosen = candidates.filter(function (c) { return c.s > 0; }).slice(0, maxLines);
    if (!chosen.length) return [SC.localizeSyntax(entry.syntax[0])];
    return chosen.map(function (c) { return c.text; });
  }

  // Находит конкретную строку из примера кода, если многословный запрос совпал с кодом в example
  function matchedCodeLine(entry, rawQuery) {
    var pq = typeof rawQuery === "string" ? parseQuery(rawQuery) : rawQuery;
    if (!pq || !pq.required.length) return "";
    var exText = SC.localizeCode(entry.example);
    var lines = String(exText || "").split(/\r?\n/);
    var best = "", bestS = 0;
    lines.forEach(function (rawLine) {
      var trimmed = rawLine.trim();
      if (!trimmed || trimmed.indexOf("#") === 0) return;
      var ln = norm(trimmed);
      var ws = tokenizeWords(ln);
      var s = 0;
      if (pq.phrase.length >= 3 && ln.indexOf(pq.phrase) >= 0) s += 110;
      s += matchOrderedOnLine(ln, ws, pq.required);
      if (pq.required.length >= 2) s += matchSameLine(ws, pq.required);
      if (s > bestS && s >= 55) {
        bestS = s;
        best = trimmed;
      }
    });
    return best;
  }

  function highlightTerms(text, rawQuery) {
    var src = String(text || "");
    var pq = typeof rawQuery === "string" ? parseQuery(rawQuery) : rawQuery;
    if (!pq || !pq.allTerms || !pq.allTerms.length) return SC.esc(src);
    var low = norm(src);
    var hits = [];

    // Сначала подсвечиваем фразу с пробелами целиком, если она встретилась подряд!
    if (pq.phrase && pq.phrase.indexOf(" ") >= 0 && pq.phrase.length >= 3) {
      var pAt = low.indexOf(pq.phrase);
      while (pAt >= 0) {
        var pEnd = pAt + pq.phrase.length;
        while (pEnd < low.length && /[a-zа-я0-9_-]/.test(low.charAt(pEnd)) && pEnd - pAt < pq.phrase.length + 6) pEnd++;
        hits.push([pAt, pEnd]);
        pAt = low.indexOf(pq.phrase, pEnd);
      }
    }

    pq.allTerms.forEach(function (t) {
      if (!t) return;
      var at = low.indexOf(t);
      while (at >= 0) {
        // Для 1-буквенных префиксов (после пробела, например "set b") подсвечиваем только начало слова!
        var prevCh = at > 0 ? low.charAt(at - 1) : " ";
        var wordStart = !/[a-zа-я0-9_]/.test(prevCh);
        var end = at + t.length;
        if (t.length >= 2 || wordStart) {
          while (end < low.length && /[a-zа-я0-9_-]/.test(low.charAt(end)) && end - at < t.length + 6) end++;
          hits.push([at, end]);
        }
        at = low.indexOf(t, at + Math.max(1, t.length));
      }
    });

    if (!hits.length) return SC.esc(src);
    hits.sort(function (a, b) { return a[0] - b[0] || b[1] - a[1]; });
    var out = "", pos = 0;
    for (var i = 0; i < hits.length; i++) {
      var h0 = hits[i][0], h1 = hits[i][1];
      if (h0 < pos) h0 = pos;
      if (h1 <= h0) continue;
      out += SC.esc(src.slice(pos, h0)) + "<mark>" + SC.esc(src.slice(h0, h1)) + "</mark>";
      pos = h1;
    }
    return out + SC.esc(src.slice(pos));
  }

  function buildSnippet(entry, rawQuery) {
    var pq = typeof rawQuery === "string" ? parseQuery(rawQuery) : rawQuery;
    if (!pq || !pq.required.length) return "";
    var rawDesc = SC.tr(entry.desc).replace(/\*\*([^*]+)\*\*/g, "$1").replace(/`([^`]+)`/g, "$1");
    var lines = rawDesc.split(/\n+|(?<=[.!?])\s+/).map(function (s) { return s.replace(/^[•\-–—]\s*/, "").trim(); }).filter(Boolean);
    if (!lines.length) return "";
    var bestLine = lines[0], bestScore = -1;
    lines.forEach(function (line) {
      var low = norm(line);
      var s = low.indexOf(pq.phrase) >= 0 ? 30 : 0;
      pq.required.forEach(function (c) {
        if (low.indexOf(c.raw) >= 0) s += 6;
        else if (c.stem.length >= 3 && low.indexOf(c.stem) >= 0) s += 5;
        else {
          for (var k = 0; k < c.syns.length; k++) {
            if (c.syns[k].length >= 3 && low.indexOf(c.syns[k]) >= 0) { s += 2; break; }
          }
        }
      });
      if (s > bestScore) { bestScore = s; bestLine = line; }
    });
    if (bestLine.length > 175) bestLine = bestLine.slice(0, 172).replace(/\s+\S*$/, "") + "…";
    return highlightTerms(bestLine, pq);
  }

  SC.Search = {
    parseQuery: parseQuery,
    highlight: highlightTerms,
    snippet: buildSnippet,
    matchedSyntaxLines: matchedSyntaxLines,
    matchedCodeLine: matchedCodeLine,
    searchEntries: function (rawQuery, opts) {
      ensureIndex();
      opts = opts || {};
      var pq = parseQuery(rawQuery);
      var anyCat = opts.cats && Object.keys(opts.cats).some(function (k) { return opts.cats[k]; });
      var strictList = [];
      var relaxedList = [];

      for (var i = 0; i < ENTRY_INDEX.length; i++) {
        var doc = ENTRY_INDEX[i];
        var e = doc.entry;
        if (anyCat && !opts.cats[e.category]) continue;
        if (opts.onlyNew && e.since !== DOCS.syntax.version) continue;
        if (!pq.required.length) {
          strictList.push({ entry: e, score: 1 });
          continue;
        }
        var res = scoreEntryDoc(doc, pq);
        if (res.fullMatch && res.score > 0) {
          strictList.push({ entry: e, score: res.score });
        } else if (res.score >= 16 && res.matchedReq >= Math.max(1, pq.required.length - 1)) {
          relaxedList.push({ entry: e, score: res.score });
        }
      }

      // Pass 1: если есть карточки, покрывающие ВСЕ ключевые слова запроса — показываем именно их без лишнего шума!
      var finalOut = strictList.length > 0 ? strictList : relaxedList.slice(0, 15);
      finalOut.sort(function (a, b) {
        if (pq.required.length && Math.abs(b.score - a.score) > 0.01) return b.score - a.score;
        return (CAT_MAP[a.entry.category].order - CAT_MAP[b.entry.category].order) || (a.entry.order - b.entry.order);
      });
      return opts.withScores ? finalOut : finalOut.map(function (x) { return x.entry; });
    },
    searchExamples: function (rawQuery, limit) {
      ensureIndex();
      var pq = parseQuery(rawQuery);
      if (!pq.required.length) {
        return EXAMPLE_INDEX.map(function (d) { return d.ex; }).reverse();
      }
      var strictEx = [], relaxEx = [];
      for (var i = 0; i < EXAMPLE_INDEX.length; i++) {
        var doc = EXAMPLE_INDEX[i];
        var matched = 0, sc = 0;
        for (var k = 0; k < pq.required.length; k++) {
          var m = matchSingleConcept(doc, pq.required[k]);
          if (m > 0) { matched++; sc += m; }
        }
        if (!matched) continue;
        if (doc.titleNorm.indexOf(pq.phrase) >= 0) sc += 90;
        else sc += matchOrderedOnLine(doc.titleNorm, doc.titleWords, pq.required);
        for (var cl = 0; cl < doc.codeLines.length; cl++) {
          if (pq.phrase.length >= 3 && doc.codeLines[cl].indexOf(pq.phrase) >= 0) { sc += 45; break; }
        }
        if (matched === pq.required.length) strictEx.push({ ex: doc.ex, score: sc, order: doc.order });
        else if (matched >= Math.max(1, pq.required.length - 1) && sc >= 14) relaxEx.push({ ex: doc.ex, score: sc * 0.5, order: doc.order });
      }
      var chosen = strictEx.length ? strictEx : relaxEx;
      chosen.sort(function (a, b) { return b.score - a.score || b.order - a.order; });
      var list = chosen.map(function (x) { return x.ex; });
      return limit ? list.slice(0, limit) : list;
    }
  };

  /* ==========================================================================
   * ВСТРОЕННЫЙ УМНЫЙ СИНТЕЗАТОР SCRIPTCRAFT (SC.AI v3)
   * Настоящий композиционный генератор .sc кода по описанию на RU/EN + память диалога
   * ========================================================================== */
  var AI_CONF_KEY = "sc-ai-config";
  var aiSession = { lastSpec: null, lastQuestion: "" };

  function loadAiConfig() {
    try {
      var raw = localStorage.getItem(AI_CONF_KEY);
      if (raw) return JSON.parse(raw);
    } catch (e) { /* ignore */ }
    return { provider: "builtin", apiKey: "", endpoint: "https://api.openai.com/v1/chat/completions", model: "gpt-4o-mini" };
  }
  function saveAiConfig(cfg) {
    try { localStorage.setItem(AI_CONF_KEY, JSON.stringify(cfg)); } catch (e) { /* ignore */ }
  }

  // Словари сущностей Minecraft для точного понимания русских запросов
  var ITEM_DICT = [
    [/незеритов\w*\s+меч|netherite\s+sword/, "netherite_sword"],
    [/алмазн\w*\s+меч|diamond\s+sword/, "diamond_sword"],
    [/железн\w*\s+меч|iron\s+sword/, "iron_sword"],
    [/золотым?\s+меч|золот\w*\s+меч|golden\s+sword/, "golden_sword"],
    [/каменн\w*\s+меч|stone\s+sword/, "stone_sword"],
    [/деревянн\w*\s+меч|wooden\s+sword/, "wooden_sword"],
    [/алмазн\w*\s+кирк|diamond\s+pickaxe/, "diamond_pickaxe"],
    [/алмазн\w*\s+топор|diamond\s+axe/, "diamond_axe"],
    [/золот\w*\s+яблок|гэпл|golden\s+apple/, "golden_apple"],
    [/зачарованн\w*\s+золот\w*\s+яблок|enchanted\s+golden\s+apple/, "enchanted_golden_apple"],
    [/огненн\w*\s+стерж|палк\w*\s+ифрит|blaze\s+rod/, "blaze_rod"],
    [/жемчуг\w*\s+эндер|эндер\s*перл|ender\s+pearl/, "ender_pearl"],
    [/тотем\w*|totem/, "totem_of_undying"],
    [/алмаз(?!н)|diamond(?!\s*_|\s*sword|\s*pick)/, "diamond"],
    [/изумруд|emerald/, "emerald"],
    [/золот\w*\s+слит|gold\s+ingot/, "gold_ingot"],
    [/железн\w*\s+слит|iron\s+ingot/, "iron_ingot"],
    [/незерит\w*\s+слит|netherite\s+ingot/, "netherite_ingot"],
    [/яблок|apple/, "apple"],
    [/хлеб|bread/, "bread"],
    [/стейк|говядин|cooked\s+beef|steak/, "cooked_beef"],
    [/морков|carrot/, "carrot"],
    [/палк\w*|stick/, "stick"],
    [/лук(?!а\s)|bow/, "bow"],
    [/арбалет|crossbow/, "crossbow"],
    [/стрел\w*|arrow/, "arrow"],
    [/трезуб\w*|trident/, "trident"],
    [/удочк\w*|fishing\s+rod/, "fishing_rod"],
    [/снеж\w*|snowball/, "snowball"],
    [/щит|shield/, "shield"],
    [/маяк|beacon/, "beacon"],
    [/сундук|chest/, "chest"],
    [/динамит|тнт|\btnt\b/, "tnt"],
    [/камен\w*| булыжник|stone/, "stone"],
    [/бедрок|коренн\w*|bedrock/, "bedrock"],
    [/факел|torch/, "torch"],
    [/книг\w*|book/, "book"],
    [/компас|compass/, "compass"],
    [/часы|clock/, "clock"]
  ];

  var EFFECT_DICT = [
    [/скорост|быстрот|speed/, "speed"],
    [/медлительн|замедлен|slowness/, "slowness"],
    [/сил[ауые]|strength/, "strength"],
    [/прыгучест|высокий\s+прыжок|jump\s*boost/, "jump_boost"],
    [/регенерац|восстановлен|regeneration/, "regeneration"],
    [/сопротивлен|защит\w*\s+эффект|resistance/, "resistance"],
    [/огнестойк|защит\w*\s+от\s+огня|fire\s*resistance/, "fire_resistance"],
    [/невидим|инвиз|invisibility/, "invisibility"],
    [/слепот|blindness/, "blindness"],
    [/ночн\w*\s+зрен|night\s*vision/, "night_vision"],
    [/слабост|weakness/, "weakness"],
    [/иссушен|визер|wither/, "wither"],
    [/левитац|взлет|levitation/, "levitation"],
    [/плавн\w*\s+паден|медленн\w*\s+паден|slow\s*falling/, "slow_falling"],
    [/свечен\w*\s+эффект|подсветк|glowing/, "glowing"],
    [/спешк|ускорен\w*\s+копан|haste/, "haste"]
  ];

  var MOB_DICT = [
    [/зомби|zombie/, "minecraft:zombie"],
    [/скелет|skeleton/, "minecraft:skeleton"],
    [/крипер|creeper/, "minecraft:creeper"],
    [/паук|spider/, "minecraft:spider"],
    [/эндермен|странник|enderman/, "minecraft:enderman"],
    [/жител|villager/, "minecraft:villager"],
    [/волк|собак|wolf/, "minecraft:wolf"],
    [/дракон|ender_dragon/, "minecraft:ender_dragon"],
    [/голем|iron_golem/, "minecraft:iron_golem"],
    [/ведьм|witch/, "minecraft:witch"],
    [/ифрит|блейз|blaze/, "minecraft:blaze"],
    [/слизн|слайм|slime/, "minecraft:slime"]
  ];

  var CMD_SLUG_GUESS = [
    [/магазин|шоп|купить|shop|store/, "shop"],
    [/кит|набор|стартов|kit/, "kit"],
    [/спавн|лобби|spawn|hub|lobby/, "spawn"],
    [/хил|вылеч|лечен|heal/, "heal"],
    [/корм|еда| голод|feed/, "feed"],
    [/полет|летать|флай|fly/, "fly"],
    [/режим|гейммод|гм|gamemode/, "gamemode"],
    [/скин|одежд|костюм|skin/, "skin"],
    [/меню|профил|menu/, "menu"],
    [/босс|призвать|boss/, "boss"],
    [/баланс|монет|деньг|balance|money|coins/, "balance"],
    [/очист|инвентар|clear/, "clearinv"]
  ];

  // Проверка целого слова для кириллицы и латиницы (\b в JS работает только для ASCII!)
  function hasWord(q, pattern) {
    return new RegExp("(?:^|[^а-яa-z0-9_])(?:" + pattern + ")(?:$|[^а-яa-z0-9_])").test(q);
  }

  function extractDurationFromText(q) {
    var m = q.match(/(\d+(?:\.\d+)?)\s*(секунд[а-я]*|сек(?:унд[а-я]*)?|мин[а-я]*|тик[а-я]*|ч(?:ас[а-я]*)?|seconds?|secs?|minutes?|mins?|ticks?)(?=$|[^а-яa-z])/);
    if (!m) return null;
    var n = parseFloat(m[1]);
    var u = m[2];
    if (/^мин|min/.test(u)) return { val: Math.round(n * 60), unit: "seconds" };
    if (/^ч|hour/.test(u)) return { val: Math.round(n * 3600), unit: "seconds" };
    if (/^тик|tick/.test(u)) return { val: Math.round(n), unit: "ticks" };
    return { val: n, unit: "seconds" };
  }

  function extractCooldownDuration(q) {
    var m = q.match(/(?:кулдаун[а-я]*|кд|откат[а-я]*|cooldown)\s*(?:на\s*)?(\d+(?:\.\d+)?)\s*(секунд[а-я]*|сек[а-я]*|мин[а-я]*|тик[а-я]*|seconds?|secs?|s|minutes?|mins?|m|ticks?)?/);
    if (m) {
      var n = parseFloat(m[1]);
      var u = m[2] || "сек";
      if (/^мин|^m/.test(u)) return { val: Math.round(n * 60), unit: "seconds" };
      if (/^тик|^t/.test(u)) return { val: Math.round(n), unit: "ticks" };
      return { val: n, unit: "seconds" };
    }
    var m2 = q.match(/раз\s+в\s+(\d+(?:\.\d+)?)\s*(секунд[а-я]*|сек[а-я]*|мин[а-я]*|тик[а-я]*)/);
    if (m2) return extractDurationFromText(m2[0]);
    return null;
  }

  function extractQuotes(raw) {
    var res = [];
    var re = /["«]([^"»\r\n]+)["»]/g, m;
    while ((m = re.exec(raw))) res.push(m[1]);
    return res;
  }

  function extractUrl(raw) {
    var m = raw.match(/https?:\/\/[^\s"'»]+/i);
    return m ? m[0] : null;
  }

  function extractCoords(raw) {
    var m = raw.match(/(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)\s+(-?\d+(?:\.\d+)?)/);
    return m ? (m[1] + " " + m[2] + " " + m[3]) : null;
  }

  // Извлекает структурированную спецификацию скрипта из естественного текста (и умеет дополнять прошлый ответ!)
  function parseScriptIntent(rawQuestion, prevSpec) {
    var q = norm(rawQuestion);
    var isFollowUp = prevSpec && /^(а\s+|и\s+|еще\s+|теперь\s+|добавь|убери|измени|сделай\s+тут|пусть\s+еще|также|also\s+|and\s+|add\s+|now\s+|make\s+it)/.test(q);

    var spec = isFollowUp ? JSON.parse(JSON.stringify(prevSpec)) : {
      kind: null, // "define-item" | "define-block" | "define-entity" | "define-skin" | "gui" | "hud" | "script"
      trigger: null,
      cmdName: null,
      cmdArgs: "",
      permission: null,
      opCheck: null, // "op" | "not_op"
      holdingItem: null,
      blockFilter: null,
      worldFilter: null,
      sneakCheck: false,
      cooldown: null,
      priceCoins: null,
      cancelEvent: false,
      actions: [],
      explanations: []
    };

    var quotes = extractQuotes(rawQuestion);
    var url = extractUrl(rawQuestion);
    var dur = extractDurationFromText(q);
    var cdDur = extractCooldownDuration(q);
    var coords = extractCoords(rawQuestion);

    // 1. Определение вида структуры верхнего уровня (define / GUI / HUD)
    if (!isFollowUp) {
      if (/(созда[а-я]*|сдела[а-я]*|добав[а-я]*|опиш[а-я]*|define)\s+(?:свой\s+|кастомн[а-я]*\s+|нов[а-я]*\s+|3d\s+)?(блок|плит[а-я]*|ступен[а-я]*|мебел[а-я]*|стол|стул|block|slab|stairs)/.test(q) || /\bdefine\s+block\b/.test(q)) {
        spec.kind = "define-block";
      } else if (/(созда[а-я]*|сдела[а-я]*|добав[а-я]*|define)\s+(?:свой\s+|кастомн[а-я]*\s+|нов[а-я]*\s+|3d\s+)?(предмет|оружи[а-я]*|меч|пушк[а-я]*|винтовк[а-я]*|еду|напиток|item|weapon)/.test(q) || /\bdefine\s+item\b/.test(q)) {
        spec.kind = "define-item";
      } else if (/(созда[а-я]*|сдела[а-я]*|добав[а-я]*|define)\s+(?:сво[а-я]*\s+|кастомн[а-я]*\s+|3d\s+)?(моба|босса|сущност[а-я]*|турел[а-я]*|entity|boss|turret)/.test(q) || /\bdefine\s+entity\b/.test(q)) {
        spec.kind = "define-entity";
      } else if (/\bdefine\s+skin\b|(пресет\s+скин)/.test(q)) {
        spec.kind = "define-skin";
      } else if (/(гуи|меню|экран|окно|магазин[а-я]*\s+с\s+кнопк|магазин[а-я]*\s+\/|gui|open\s+screen)/.test(q) && !/закрыт[а-я]*\s+меню|on\s+screen/.test(q)) {
        spec.kind = "gui";
      } else if (/(хад|оверлей|\bhud\b|полоск[а-я]*\s+хп|полоск[а-я]*\s+здоров|интерфейс\s+на\s+экран)/.test(q)) {
        spec.kind = "hud";
      }
    }

    // 2. Определение команды или ивента (триггера)
    var slashMatch = rawQuestion.match(/(?:^|\s)\/([a-zA-Z0-9_-]{1,24})/);
    var namedCmdMatch = q.match(/команд[ауеы]\s+([a-z0-9_-]{2,20})|command\s+([a-z0-9_-]{2,20})/);
    if (slashMatch && slashMatch[1] !== "sc" && slashMatch[1] !== "scriptcraft") {
      spec.cmdName = slashMatch[1].toLowerCase();
      spec.trigger = "command";
    } else if (namedCmdMatch) {
      spec.cmdName = (namedCmdMatch[1] || namedCmdMatch[2]).toLowerCase();
      spec.trigger = "command";
    } else if (!spec.trigger && /(команд[ауеы]|по\s+команде|\bcommand\b)/.test(q)) {
      spec.trigger = "command";
      spec.cmdName = "mycmd";
      for (var cg = 0; cg < CMD_SLUG_GUESS.length; cg++) {
        if (CMD_SLUG_GUESS[cg][0].test(q)) { spec.cmdName = CMD_SLUG_GUESS[cg][1]; break; }
      }
    }

    if (!spec.trigger) {
      if ((/каждые|автосообщ|таймер/.test(q) || /\bevery\s+\d+/.test(q)) && !hasWord(q, "кулдаун|кд|откат|cooldown")) {
        var evDur = dur || { val: 60, unit: "seconds" };
        spec.trigger = "every " + evDur.val + " " + evDur.unit + ":";
      } else if (/перв[а-я]*\s+(?:вход|заход)|впервые\s+заход|нович[а-я]*|first\s+join/.test(q)) spec.trigger = "on first join:";
      else if (/(?:при\s+|когда\s+|после\s+)?(?:вход[а-я]*|заход[а-я]*|зашел|подключ)|on\s+join/.test(q)) spec.trigger = "on join:";
      else if (/(?:при\s+|когда\s+)?(?:выход[а-я]*|вышел|ливнул)|on\s+quit/.test(q)) spec.trigger = "on quit:";
      else if (/(?:при\s+|когда\s+|после\s+)?(?:смерт[а-я]*|умер|погиб)|on\s+death/.test(q)) spec.trigger = "on death:";
      else if (/возрожден[а-я]*|респавн|on\s+respawn/.test(q)) spec.trigger = "on respawn:";
      else if (/убийств[а-я]*|убил\s+|on\s+kill/.test(q)) spec.trigger = "on kill:";
      else if (/получен[а-я]*\s+урон|нан[а-я]*\s+урон|урон[а-я]*\s+по|on\s+damage/.test(q)) spec.trigger = "on damage:";
      else if (/лкм.*воздух|left\s*click\s+air/.test(q)) spec.trigger = "on left click air:";
      else if (/лкм.*блок|left\s*click\s+block/.test(q)) spec.trigger = "on left click block:";
      else if (/лкм|лев[а-я]*\s+клик|клик[а-я]*\s+лев|left\s*click/.test(q)) spec.trigger = "on left click:";
      else if (/зажа[а-я]*\s+пкм|удержив[а-я]*\s+пкм|start\s+using|on\s+using/.test(q)) spec.trigger = "on start using:";
      else if (/пкм.*нпс|клик.*нпс|npc\s+click/.test(q)) spec.trigger = "on npc click:";
      else if (/пкм|прав[а-я]*\s+клик|клик[а-я]*\s+прав|right\s*click/.test(q)) spec.trigger = "on right click:";
      else if (/(?:при\s+|когда\s+)?(?:удар[а-я]*|атак[а-я]*|бьет)|on\s+attack/.test(q)) spec.trigger = "on attack:";
      else if (/слома[а-я]*|лома[а-я]*\s+блок|вскоп[а-я]*|копа[а-я]*|разруш[а-я]*|on\s+break/.test(q)) spec.trigger = "on break:";
      else if (/постав[а-я]*\s+блок|установ[а-я]*\s+блок|строит|on\s+place/.test(q)) spec.trigger = "on place:";
      else if (/выброс[а-я]*|дропну[а-я]*|выкину[а-я]*|on\s+drop/.test(q)) spec.trigger = "on drop:";
      else if (/подобра[а-я]*|подня[а-я]*\s+предмет|on\s+pickup/.test(q)) spec.trigger = "on pickup:";
      else if (/съел|выпил|скушал|on\s+consume/.test(q)) spec.trigger = "on consume:";
      else if (/писа[а-я]*\s+в\s+чат|сообщен[а-я]*\s+в\s+чат|фильтр\s+чат|on\s+chat/.test(q)) spec.trigger = "on chat:";
      else if (/прыж[а-я]*|прыгну[а-я]*|двойн[а-я]*\s+прыж|on\s+jump/.test(q)) spec.trigger = "on jump:";
      else if (/присед[а-я]*|нажа[а-я]*\s+шифт|on\s+sneak/.test(q)) spec.trigger = "on sneak:";
      else if (/побежа[а-я]*|спринт|on\s+sprint/.test(q)) spec.trigger = "on sprint:";
      else if (/смен[а-я]*\s+мир|перешел\s+в\s+мир|world\s+change/.test(q)) spec.trigger = "on world change:";
      else if (/смен[а-я]*\s+режим|смен[а-я]*\s+гм|gamemode\s+change/.test(q)) spec.trigger = "on gamemode change:";
      else if (/нажа[а-я]*\s+клавиш[а-я]*\s+([a-z0-9])|key\s+([a-z0-9])\b/.test(q)) {
        var km = q.match(/нажа[а-я]*\s+клавиш[а-я]*\s+([a-z0-9])|key\s+([a-z0-9])\b/);
        spec.trigger = "on key " + (km[1] || km[2]) + ":";
      } else if (/откры[а-я]*\s+(инвентар|сундук|наковальн|печк|верстак)|on\s+open/.test(q)) {
        var menuM = /сундук|chest/.test(q) ? "chest" : (/наковальн|anvil/.test(q) ? "anvil" : "inventory");
        spec.trigger = "on open " + menuM + ":";
      }
    }

    // 3. Извлечение предметов (с точным количеством перед каждым предметом!), мобов, зелий, условий и кулдауна
    var foundItems = [];
    ITEM_DICT.forEach(function (pair) {
      var srcCy = pair[0].source.replace(/\\w\*/g, "[а-яa-z]*");
      var itemRe = new RegExp("(?:(\\d+)\\s*(?:шт[а-я]*\\s+)?)?(?:" + srcCy + ")");
      var im = q.match(itemRe);
      if (im && !foundItems.some(function (x) { return x.id === pair[1]; })) {
        foundItems.push({ id: pair[1], count: im[1] ? parseInt(im[1], 10) : 1 });
      }
    });
    var foundEffects = [];
    EFFECT_DICT.forEach(function (pair) {
      var efRe = new RegExp(pair[0].source.replace(/\\w\*/g, "[а-яa-z]*"));
      if (efRe.test(q) && foundEffects.indexOf(pair[1]) < 0) foundEffects.push(pair[1]);
    });
    var foundMob = null;
    for (var mi = 0; mi < MOB_DICT.length; mi++) {
      var mRe = new RegExp(MOB_DICT[mi][0].source.replace(/\\w\*/g, "[а-яa-z]*"));
      if (mRe.test(q)) { foundMob = MOB_DICT[mi][1]; break; }
    }

    var permMatch = rawQuestion.match(/(?:permission|право|пермишен[а-я]*)\s+["«]?([a-z0-9_.-]+\.[a-z0-9_.-]+)["»]?/i);
    if (permMatch) spec.permission = permMatch[1];
    else if (hasWord(q, "вип|vip")) spec.permission = "server.vip";

    if (/не\s+оп|не\s+админ|кроме\s+(?:оп|админ|оператор)|not\s+op/.test(q)) spec.opCheck = "not_op";
    else if (/только\s+(?:оп|админ|оператор)|если\s+(?:оп|админ)|is\s+op/.test(q)) spec.opCheck = "op";

    if (/(?:держ[а-я]*|в\s+руке|палкой|мечом|стержнем|holding|with\s+a\s+)/.test(q) && foundItems.length && !/выда[а-я]*|дать|give/.test(q)) {
      spec.holdingItem = foundItems[0].id;
    }

    var worldM = rawQuestion.match(/(?:в\s+мире\s+|мир\s+|in\s+world\s+|world\s+)["«]?([a-zA-Z0-9_:-]+)["»]?/i);
    if (worldM && !/^(игрока|майнкрафт|player)$/i.test(worldM[1])) {
      spec.worldFilter = worldM[1];
    }

    if (cdDur || hasWord(q, "кулдаун|кд|откат|cooldown")) {
      spec.cooldown = cdDur || dur || { val: 5, unit: "seconds" };
    }

    var priceM = q.match(/(?:за|цена|стоимост[а-я]*|снять|списа[а-я]*)\s+(\d+)\s*(?:монет|рубл|доллар|очк|баланс|coins?|money)/);
    if (priceM) spec.priceCoins = parseInt(priceM[1], 10);

    if (/запрет[а-я]*|отмен[а-я]*|нельзя|блокир[а-я]*\s+(?:урон|ломан|установ|чат|выброс|инвентар)|cancel\s+event/.test(q)) {
      spec.cancelEvent = true;
    }

    // 4. Извлечение цепочки действий (Actions)
    var newActions = [];
    var ru = SC.lang === "ru";

    // Выдача предметов
    if (foundItems.length && /(?:выда|дать|давать|получа|набор|кит|give)/.test(q)) {
      foundItems.forEach(function (it) {
        newActions.push("give player " + it.count + " " + it.id);
      });
    }

    // Эффекты зелий
    if (foundEffects.length) {
      var effDurM = q.match(/(?:эффект[а-я]*|скорост[а-я]*|сил[а-я]*|регенерац[а-я]*|прыгучест[а-я]*|невидим[а-я]*|speed|strength|regeneration)\s+(?:на\s+|for\s+)?(\d+)\s*(секунд[а-я]*|сек[а-я]*|мин[а-я]*|тик[а-я]*|seconds?|s|ticks?)?/);
      var effDur = effDurM ? (extractDurationFromText(effDurM[1] + " " + (effDurM[2] || "сек")) || { val: 10, unit: "seconds" }) : (dur || { val: 10, unit: "seconds" });
      var lvlM = q.match(/(?:уров[а-я]*|лвл|level|lvl)\s*(\d+)/);
      var lvl = lvlM ? parseInt(lvlM[1], 10) : 1;
      foundEffects.forEach(function (ef) {
        newActions.push("give player effect " + ef + " for " + effDur.val + " " + effDur.unit + " level " + lvl);
      });
    }

    // Лечение / голод / урон
    if (/вылеч[а-я]*|похил[а-я]*|восстанов[а-я]*\s+(?:хп|здоров)/.test(q) || hasWord(q, "хил|heal")) {
      var healAmt = q.match(/(?:на|by)\s+(\d+)\s*(?:хп|серд|hp)?/);
      newActions.push(healAmt ? ("heal player by " + healAmt[1]) : "heal player");
    }
    if (/покорм[а-я]*|накорм[а-я]*|восстанов[а-я]*\s+голод/.test(q) || hasWord(q, "feed")) {
      newActions.push("feed player");
    }
    if (/нанес[а-я]*\s+урон|удар[а-я]*\s+на\s+\d+|отня[а-я]*\s+\d+\s*хп/.test(q)) {
      var dmgM = q.match(/(\d+)\s*(?:урон|хп|серд|damage|hp)/);
      newActions.push("damage player by " + (dmgM ? dmgM[1] : 4));
    }

    // Режим игры / полёт
    if ((/режим|гейммод/.test(q) || hasWord(q, "гм|gamemode")) && spec.cmdName !== "gamemode") {
      var gm = /креатив|творческ|creative/.test(q) ? "creative"
        : (/приключен|adventure/.test(q) ? "adventure"
        : (/наблюдател|спектатор|spectator/.test(q) ? "spectator" : "survival"));
      newActions.push("set gamemode of player to " + gm);
    }
    if (/полет|летать/.test(q) || hasWord(q, "флай|fly")) {
      newActions.push("set flying of player to true");
    }

    // Телепорт / рывок
    if (/рывок|дэш|бросок\s+вперед|двойн[а-я]*\s+прыж|подброс[а-я]*|толкну[а-я]*|push|dash/.test(q)) {
      newActions.push("push player ~~vector(0, 0.55, 1.35)");
    } else if (/телепорт[а-я]*|перемест[а-я]*|на\s+спавн/.test(q) || hasWord(q, "тп|teleport")) {
      if (coords) newActions.push("teleport player to " + coords);
      else if (/спавн|лобби|spawn|lobby/.test(q)) newActions.push("if {spawn} is set:\n\t\tteleport player to {spawn}");
      else newActions.push("teleport player to 0 80 0");
    }

    // Монеты / переменные / статистика
    var addCoinsM = q.match(/(?:дава[а-я]*|начисл[а-я]*|добав[а-я]*|плюс|\+)\s*(\d+)\s*(?:монет|очк|баланс|coins?|money)/);
    if (addCoinsM) newActions.push("add " + addCoinsM[1] + " to {coins::%player%}");
    var remCoinsM = q.match(/(?:снима[а-я]*|отним[а-я]*|штраф|минус)\s*(\d+)\s*(?:монет|очк|баланс|coins?|money)/);
    if (remCoinsM && !spec.priceCoins) newActions.push("remove " + remCoinsM[1] + " from {coins::%player%}");

    // Скины / слои / плащи
    if ((/скин|одежд[а-я]*\s+сло|плащ/.test(q) || hasWord(q, "skin|cape")) && spec.kind !== "define-skin") {
      if (/сброс[а-я]*\s+скин|reset\s+skin/.test(q)) {
        newActions.push("reset skin of player");
      } else {
        var skinSrc = url || "https://example.com/skins/hero.png";
        var modelFlag = /алекс|тонк[а-я]*|alex|slim/.test(q) ? " model alex" : " model steve";
        if (!/только\s+слой|только\s+плащ/.test(q)) {
          newActions.push('set skin of player to "' + skinSrc + '"' + modelFlag + (/прозрач|translucent/.test(q) ? " translucent" : ""));
        }
        if (/слой|одежд|жилет|халат|костюм|layer/.test(q)) {
          newActions.push('add skin layer "my_rp:textures/skins/outfit_layer.png" to player');
        }
        if (/плащ|элитр|cape/.test(q)) {
          newActions.push('set cape of player to "my_rp:textures/capes/royal_cape.png"');
        }
      }
    }

    // Призыв моба / 3D босса / NPC
    if (/призв[а-я]*|заспавн[а-я]*|спавн[а-я]*\s+(?:моба|босса|нпс|зомби|скелет)|spawn\s+(?:entity|npc|geo)/.test(q)) {
      if (/нпс|\bnpc\b|торговц|жител[а-я]*\s+с\s+скин/.test(q)) {
        newActions.push('spawn npc "trader" at player named "' + (ru ? "&6★ Торговец" : "&6★ Merchant") + '" skin "' + (url || "Notch") + '" wide look true');
      } else if (/3d|босс|гекко|gecko|geo/.test(q)) {
        newActions.push('spawn geo entity "gecko:cyber_guardian" at player\n\tplay geo animation "roar" on last spawned entity once');
      } else {
        newActions.push('spawn entity "' + (foundMob || "minecraft:zombie") + '" at player named "' + (ru ? "&cСтраж" : "&cGuard") + '" with health 40');
      }
    }

    // Партиклы / звук / тряска камеры / катсцена
    if (/партикл[а-я]*|частиц[а-я]*|огонь|плам[а-я]*|сердечк|искр|дым|particle/.test(q)) {
      var partName = /серд|heart/.test(q) ? "heart" : (/дым|smoke/.test(q) ? "large_smoke" : (/эндер|end_rod/.test(q) ? "end_rod" : "flame"));
      if (/круг|кольц|ring/.test(q)) newActions.push("spawn particle ring " + partName + " at player radius 1.5 count 24");
      else newActions.push("spawn particle " + partName + " at player count 20");
    }
    if (/звук|озвуч[а-я]*|проигра[а-я]*\s+звук|\bsound\b/.test(q)) {
      var snd = /взрыв|explode/.test(q) ? "entity.generic.explode"
        : (/уров[а-я]*|levelup/.test(q) ? "entity.player.levelup"
        : (/наковальн|anvil/.test(q) ? "block.anvil.land"
        : (/огн|блейз|blaze/.test(q) ? "entity.blaze.shoot" : "entity.experience_orb.pickup")));
      newActions.push("play sound " + snd + " to player with volume 0.9 pitch 1.1");
    }
    if (/тряск[а-я]*\s+камер|землетряс|shake\s+camera/.test(q)) {
      newActions.push("shake camera of player intensity 0.6 for 15 ticks");
    }
    if (/катсцен[а-я]*|пролет\s+камер|cutscene/.test(q)) {
      newActions.push('play cutscene for player points "~0 ~2.2 ~5; ~4 ~3.2 ~1; ~0 ~2 ~-4" for 5 seconds looking at player');
    }

    // Сообщения: титул, экшенбар, тост, броадкаст или чат
    var customMsg = quotes.find(function (s) { return s.indexOf("http") !== 0 && s.indexOf(".") < 0; });
    if (/титул|титл|\btitle\b/.test(q)) {
      newActions.push('send title "' + (customMsg || (ru ? "&b&lДобро пожаловать!" : "&b&lWelcome!")) + '" with subtitle "' + (ru ? "&7Приятной игры, %player%" : "&7Enjoy your stay, %player%") + '" to player');
    } else if (/экшен\s*бар|над\s+хотбар|action\s*bar/.test(q)) {
      var abDefault = spec.cancelEvent
        ? (ru ? "&cЭто действие здесь запрещено!" : "&cYou cannot do that here!")
        : (ru ? "&e⚡ Действие выполнено!" : "&e⚡ Action triggered!");
      newActions.push('send action bar "' + (customMsg || abDefault) + '" to player');
    } else if (/тост|уведомлен[а-я]*\s+сверху|\btoast\b/.test(q)) {
      newActions.push('send toast "' + (customMsg || (ru ? "&aЗадание выполнено!" : "&aQuest completed!")) + '" to player');
    } else if (/всем\s+в\s+чат|объявлен[а-я]*|на\s+весь\s+сервер|broadcast/.test(q)) {
      newActions.push('broadcast "' + (customMsg || (ru ? "&6[Сервер] &fИгрок &e%player% &fвыполнил действие!" : "&6[Server] &e%player% &ftriggered an event!")) + '"');
    } else if (/сообщен[а-я]*|написа[а-я]*\s+(?:в\s+чат\s+)?|отправ[а-я]*\s+в\s+чат|добро\s+пожалова|\bsend\b/.test(q) || (!newActions.length && spec.cancelEvent)) {
      var defMsg = spec.cancelEvent
        ? (ru ? "&cЭто действие здесь запрещено!" : "&cYou cannot do that here!")
        : (/добро\s+пожалова|welcome/.test(q)
          ? (ru ? "&aДобро пожаловать на сервер, &e%player%&a!" : "&aWelcome to the server, &e%player%&a!")
          : (ru ? "&aГотово!" : "&aDone!"));
      newActions.push('send "' + (customMsg || defMsg) + '" to player');
    }

    if (foundMob && spec.trigger === "on kill:") {
      spec.mobFilter = foundMob;
    }

    newActions.forEach(function (a) {
      if (spec.actions.indexOf(a) < 0) spec.actions.push(a);
    });

    var meaningful = !!(spec.kind || spec.trigger || spec.actions.length > 0 || spec.cooldown || spec.cancelEvent || spec.priceCoins);
    return meaningful ? spec : null;
  }

  // Компилирует собранный AST-спецификатор в чистый, готовый к запуску .sc код!
  function compileSpecToScript(spec) {
    var ru = SC.lang === "ru";

    if (spec.kind === "define-block") {
      return {
        title: "custom_block.sc",
        lang: "sc",
        summary: ru
          ? "Сгенерировано объявление кастомного блока `define block` с автоматическим расчётом хитбокса по кубам JSON-модели (`auto_hitbox: true`), горизонтальным поворотом к игроку при установке и собственной вкладкой в креативе:"
          : "Generated a custom `define block` declaration with automatic JSON-element hitbox generation (`auto_hitbox: true`), horizontal player-facing rotation, and a custom Creative tab:",
        code: (ru
          ? "namespace mymod\n\ndefine tab blocks:\n\tname: \"&6Мои блоки\"\n\ticon: \"mymod:decor_table\"\n\ndefine block decor_table:\n\tname: \"&eДеревянный стол\"\n\ttab: \"mymod:blocks\"\n\tfull: false\n\tfacing: horizontal\n\tauto_hitbox: true\n\thardness: 2.0\n\tmodel: \"mymod:block/decor_table\"\n\ttexture: \"mymod:textures/block/decor_table.png\""
          : "namespace mymod\n\ndefine tab blocks:\n\tname: \"&6My Blocks\"\n\ticon: \"mymod:decor_table\"\n\ndefine block decor_table:\n\tname: \"&eWooden Table\"\n\ttab: \"mymod:blocks\"\n\tfull: false\n\tfacing: horizontal\n\tauto_hitbox: true\n\thardness: 2.0\n\tmodel: \"mymod:block/decor_table\"\n\ttexture: \"mymod:textures/block/decor_table.png\"")
      };
    }

    if (spec.kind === "define-item") {
      return {
        title: "custom_item.sc",
        lang: "sc",
        summary: ru
          ? "Сгенерировано объявление кастомного предмета `define item` с собственной категорией в креативе (`define tab`) и обработчиком способности по клику:"
          : "Generated a custom `define item` declaration with its own Creative tab (`define tab`) and a click ability handler:",
        code: (ru
          ? "namespace mymod\n\ndefine tab gear:\n\tname: \"&bАрсенал\"\n\ticon: \"mymod:ruby_sword\"\n\ndefine item ruby_sword:\n\tname: \"&cРубиновый клинок\"\n\ttab: \"mymod:gear\"\n\ttexture: \"mymod:textures/item/ruby_sword.png\"\n\tdamage: 11\n\tattack_speed: 1.6\n\tstack: 1\n\tglow: true\n\tlore: \"&7Особый клинок с огненным ударом\"\n\non left click:\n\tif player is holding mymod:ruby_sword:\n\t\tspawn particle flame at player count 15\n\t\tplay sound entity.blaze.shoot at player with volume 0.7 pitch 1.2"
          : "namespace mymod\n\ndefine tab gear:\n\tname: \"&bArsenal\"\n\ticon: \"mymod:ruby_sword\"\n\ndefine item ruby_sword:\n\tname: \"&cRuby Blade\"\n\ttab: \"mymod:gear\"\n\ttexture: \"mymod:textures/item/ruby_sword.png\"\n\tdamage: 11\n\tattack_speed: 1.6\n\tstack: 1\n\tglow: true\n\tlore: \"&7Custom blade with fiery strikes\"\n\non left click:\n\tif player is holding mymod:ruby_sword:\n\t\tspawn particle flame at player count 15\n\t\tplay sound entity.blaze.shoot at player with volume 0.7 pitch 1.2")
      };
    }

    if (spec.kind === "define-entity") {
      return {
        title: "custom_boss.sc",
        lang: "sc",
        summary: ru
          ? "Сгенерирована структура 3D-сущности Blockbench/GeckoLib (`define entity`) с авто-генерацией яйца призыва `spawn_egg` и командой спавна с проигрыванием анимации:"
          : "Generated a 3D Blockbench/GeckoLib `define entity` definition with automatic `spawn_egg` item creation and a summon command:",
        code: (ru
          ? "namespace gecko\n\ndefine entity cyber_boss:\n\tname: \"&b&lКибер-Страж\"\n\tai: hostile\n\tmodel: \"gecko:cyber_guardian\"\n\ttexture: \"gecko:textures/entity/cyber_guardian.png\"\n\tanimation: \"gecko:cyber_guardian\"\n\tidle_animation: \"idle\"\n\twalk_animation: \"walk\"\n\tattack_animation: \"attack\"\n\thealth: 150\n\tdamage: 10\n\thitbox: 1.3x2.6\n\tspawn_egg: \"#0F172A #38BDF8\"\n\ncommand /spawnboss:\n\tpermission: 2\n\tspawn geo entity \"gecko:cyber_boss\" at player\n\tplay geo animation \"roar\" on last spawned entity once"
          : "namespace gecko\n\ndefine entity cyber_boss:\n\tname: \"&b&lCyber Guardian\"\n\tai: hostile\n\tmodel: \"gecko:cyber_guardian\"\n\ttexture: \"gecko:textures/entity/cyber_guardian.png\"\n\tanimation: \"gecko:cyber_guardian\"\n\tidle_animation: \"idle\"\n\twalk_animation: \"walk\"\n\tattack_animation: \"attack\"\n\thealth: 150\n\tdamage: 10\n\thitbox: 1.3x2.6\n\tspawn_egg: \"#0F172A #38BDF8\"\n\ncommand /spawnboss:\n\tpermission: 2\n\tspawn geo entity \"gecko:cyber_boss\" at player\n\tplay geo animation \"roar\" on last spawned entity once")
      };
    }

    if (spec.kind === "gui") {
      var price = spec.priceCoins || 100;
      var cmd = spec.cmdName || "shop";
      return {
        title: cmd + "_gui.sc",
        lang: "sc",
        summary: ru
          ? "Собран готовый скрипт интерактивного GUI-меню (`open screen`) с NanoVG-подложкой, анимациями появления/наведения (`enter_anim`, `hover_anim`), балансом игрока и серверной функцией покупки `fn:buyItem()`:"
          : "Built a complete interactive GUI menu (`open screen`) with a NanoVG panel, smooth enter/hover animations (`enter_anim`, `hover_anim`), live coin balance, and a server-side `fn:buyItem()` purchase function:",
        code: (ru
          ? "command /" + cmd + ":\n" +
            "\topen screen \"&6✦ Магазин сервера\" to player:\n" +
            "\t\tdesign: nanovg\n" +
            "\t\tbox at 0, 0 size 260, 165 anchor center color #0F172AE6 radius 12 border #38BDF855 enter_anim \"zoom_in 220ms ease_out_back\"\n" +
            "\t\ttext \"&b&lМАГАЗИН СНАРЯЖЕНИЯ\" at 0, -60 anchor center shadow\n" +
            "\t\ttext \"&7Ваш баланс: &e%{coins::%player%}% монет\" at 0, -40 anchor center\n" +
            "\t\tslot \"minecraft:diamond_sword\" at -75, -2 anchor center scale 1.4\n" +
            "\t\tbutton \"&aКупить меч (&e" + price + " мон.&a)\" at 18, -2 size 150, 26 anchor center color #10B981 hover_anim \"lift\" run \"fn:buyItem()\"\n" +
            "\t\tbutton \"&cЗакрыть\" at 0, 52 size 110, 24 anchor center color #334155 hover_anim \"scale\" close\n\n" +
            "function buyItem():\n" +
            "\tif {coins::%player%} >= " + price + ":\n" +
            "\t\tremove " + price + " from {coins::%player%}\n" +
            "\t\tgive player 1 diamond_sword\n" +
            "\t\tplay sound entity.experience_orb.pickup to player\n" +
            "\t\tsend \"&aПокупка успешно совершена!\" to player\n" +
            "\t\texecute player command \"/" + cmd + "\"\n" +
            "\telse:\n" +
            "\t\tplay sound block.note_block.bass to player\n" +
            "\t\tsend \"&cНедостаточно монет (нужно " + price + ")!\" to player"
          : "command /" + cmd + ":\n" +
            "\topen screen \"&6✦ Server Shop\" to player:\n" +
            "\t\tdesign: nanovg\n" +
            "\t\tbox at 0, 0 size 260, 165 anchor center color #0F172AE6 radius 12 border #38BDF855 enter_anim \"zoom_in 220ms ease_out_back\"\n" +
            "\t\ttext \"&b&lGEAR SHOP\" at 0, -60 anchor center shadow\n" +
            "\t\ttext \"&7Balance: &e%{coins::%player%}% coins\" at 0, -40 anchor center\n" +
            "\t\tslot \"minecraft:diamond_sword\" at -75, -2 anchor center scale 1.4\n" +
            "\t\tbutton \"&aBuy Sword (&e" + price + " coins&a)\" at 18, -2 size 150, 26 anchor center color #10B981 hover_anim \"lift\" run \"fn:buyItem()\"\n" +
            "\t\tbutton \"&cClose\" at 0, 52 size 110, 24 anchor center color #334155 hover_anim \"scale\" close\n\n" +
            "function buyItem():\n" +
            "\tif {coins::%player%} >= " + price + ":\n" +
            "\t\tremove " + price + " from {coins::%player%}\n" +
            "\t\tgive player 1 diamond_sword\n" +
            "\t\tplay sound entity.experience_orb.pickup to player\n" +
            "\t\tsend \"&aPurchase successful!\" to player\n" +
            "\t\texecute player command \"/" + cmd + "\"\n" +
            "\telse:\n" +
            "\t\tplay sound block.note_block.bass to player\n" +
            "\t\tsend \"&cNot enough coins (need " + price + ")!\" to player")
      };
    }

    if (spec.kind === "hud") {
      return {
        title: "player_hud.sc",
        lang: "sc",
        summary: ru
          ? "Сгенерирован реактивный игровой оверлей `create hud` (внутри `on join or load:`, чтобы HUD сразу обновлялся и при входе игрока, и после `/sc reload`):"
          : "Generated a reactive in-game `create hud` overlay (using `on join or load:` so it updates automatically both on join and after `/sc reload`):",
        code: (ru
          ? "on join or load:\n" +
            "\tcreate hud \"player_stats\" for player:\n" +
            "\t\tdesign: nanovg\n" +
            "\t\tbox at 10, 10 size 176, 48 anchor top_left color #0F172ACC radius 9 border #38BDF844\n" +
            "\t\ttext \"&f%player% &8· &e%{coins::%player%}% ⛃\" at 18, 16 anchor top_left shadow\n" +
            "\t\tbar value \"%health of player%\" max \"%max health of player%\" at 18, 34 size 160, 12 anchor top_left color #EF4444 smooth"
          : "on join or load:\n" +
            "\tcreate hud \"player_stats\" for player:\n" +
            "\t\tdesign: nanovg\n" +
            "\t\tbox at 10, 10 size 176, 48 anchor top_left color #0F172ACC radius 9 border #38BDF844\n" +
            "\t\ttext \"&f%player% &8· &e%{coins::%player%}% ⛃\" at 18, 16 anchor top_left shadow\n" +
            "\t\tbar value \"%health of player%\" max \"%max health of player%\" at 18, 34 size 160, 12 anchor top_left color #EF4444 smooth")
      };
    }

    // Специальный случай: команда /gamemode с перехватом ванильной
    if (spec.trigger === "command" && spec.cmdName === "gamemode") {
      return {
        title: "gamemode_override.sc",
        lang: "sc",
        summary: ru
          ? "Благодаря `commandOverridePriority = \"high\"` (включено по умолчанию в `scriptcraft/config.toml`), ваша команда `command /gamemode:` автоматически перехватывает и заменяет ванильную `/gamemode` (оригинал при этом остаётся доступен через `/minecraft:gamemode`):"
          : "With `commandOverridePriority = \"high\"` (default in `scriptcraft/config.toml`), your `command /gamemode:` automatically overrides vanilla `/gamemode` (while vanilla remains accessible via `/minecraft:gamemode`):",
        code: (ru
          ? "command /gamemode <text>:\n" +
            "\tpermission: " + (spec.permission || "server.gamemode") + "\n" +
            "\taliases: gm\n" +
            "\tif arg-1 is \"1\" or \"c\" or \"creative\":\n" +
            "\t\tset gamemode of player to creative\n" +
            "\t\tsend \"&aРежим игры переключён на &eТворческий&a!\" to player\n" +
            "\telse if arg-1 is \"0\" or \"s\" or \"survival\":\n" +
            "\t\tset gamemode of player to survival\n" +
            "\t\tsend \"&aРежим игры переключён на &eВыживание&a!\" to player\n" +
            "\telse if arg-1 is \"2\" or \"a\" or \"adventure\":\n" +
            "\t\tset gamemode of player to adventure\n" +
            "\t\tsend \"&aРежим игры переключён на &eПриключение&a!\" to player\n" +
            "\telse:\n" +
            "\t\tsend \"&eИспользование: /gamemode <0|1|2|survival|creative|adventure>\" to player"
          : "command /gamemode <text>:\n" +
            "\tpermission: " + (spec.permission || "server.gamemode") + "\n" +
            "\taliases: gm\n" +
            "\tif arg-1 is \"1\" or \"c\" or \"creative\":\n" +
            "\t\tset gamemode of player to creative\n" +
            "\t\tsend \"&aGame mode changed to &eCreative&a!\" to player\n" +
            "\telse if arg-1 is \"0\" or \"s\" or \"survival\":\n" +
            "\t\tset gamemode of player to survival\n" +
            "\t\tsend \"&aGame mode changed to &eSurvival&a!\" to player\n" +
            "\telse if arg-1 is \"2\" or \"a\" or \"adventure\":\n" +
            "\t\tset gamemode of player to adventure\n" +
            "\t\tsend \"&aGame mode changed to &eAdventure&a!\" to player\n" +
            "\telse:\n" +
            "\t\tsend \"&eUsage: /gamemode <0|1|2|survival|creative|adventure>\" to player")
      };
    }

    // Универсальная сборка кастомного скрипта из триггера + вложенных условий + кулдауна + действий
    var lines = [];
    var header = spec.trigger === "command"
      ? ("command /" + (spec.cmdName || "custom") + (spec.cmdArgs ? " " + spec.cmdArgs : "") + ":")
      : (spec.trigger || "command /custom:");
    lines.push(header);

    var indent = "\t";
    if (header.indexOf("command /") === 0 && (spec.permission || spec.opCheck === "op")) {
      lines.push(indent + "permission: " + (spec.permission || "2"));
    } else if (spec.permission) {
      lines.push(indent + 'if player has permission "' + spec.permission + '":');
      indent += "\t";
    }

    if (spec.worldFilter) {
      lines.push(indent + 'if player\'s world is "' + spec.worldFilter + '":');
      indent += "\t";
    }
    if (spec.opCheck === "not_op") {
      lines.push(indent + "if player is not op:");
      indent += "\t";
    } else if (spec.opCheck === "op" && header.indexOf("command /") !== 0) {
      lines.push(indent + "if player is op:");
      indent += "\t";
    }
    if (spec.holdingItem) {
      lines.push(indent + "if player is holding " + spec.holdingItem + ":");
      indent += "\t";
    }
    if (spec.mobFilter) {
      lines.push(indent + 'if %victim% is "' + spec.mobFilter + '":');
      indent += "\t";
    }
    if (spec.priceCoins) {
      lines.push(indent + "if {coins::%player%} < " + spec.priceCoins + ":");
      lines.push(indent + '\tsend "' + (ru ? "&cНедостаточно монет (нужно " + spec.priceCoins + ")!" : "&cNot enough coins (need " + spec.priceCoins + ")!") + '" to player');
      lines.push(indent + "\tstop");
      lines.push(indent + "remove " + spec.priceCoins + " from {coins::%player%}");
    }

    var cdVar = "{-cd_" + (spec.cmdName || "act") + "::%player%}";
    if (spec.cooldown) {
      lines.push(indent + "if " + cdVar + " is set:");
      lines.push(indent + '\tsend action bar "' + (ru ? "&cПодождите перед повторным использованием!" : "&cPlease wait before using this again!") + '" to player');
      lines.push(indent + "\tstop");
      lines.push(indent + "set " + cdVar + " to true");
    }

    if (spec.cancelEvent) {
      lines.push(indent + "cancel event");
    }

    var acts = spec.actions.length
      ? spec.actions
      : [ru ? 'send "&aСкрипт сработал!" to player' : 'send "&aScript executed!" to player'];
    acts.forEach(function (act) {
      act.split("\n").forEach(function (subLine, sIdx) {
        lines.push(indent + (sIdx > 0 ? subLine.replace(/^\t/, "") : subLine));
      });
    });

    if (spec.cooldown) {
      lines.push(indent + "wait " + spec.cooldown.val + " " + spec.cooldown.unit);
      lines.push(indent + "delete " + cdVar);
    }

    // Человеческое резюме того, что именно мы сгенерировали
    var partsDesc = [];
    if (header.indexOf("command /") === 0) partsDesc.push(ru ? "команду `/" + (spec.cmdName || "custom") + "`" : "command `/" + (spec.cmdName || "custom") + "`");
    else partsDesc.push(ru ? "обработчик `" + header + "`" : "trigger `" + header + "`");
    if (spec.worldFilter) partsDesc.push(ru ? "проверку мира `\"" + spec.worldFilter + "\"`" : "world check `\"" + spec.worldFilter + "\"`");
    if (spec.opCheck === "not_op") partsDesc.push(ru ? "исключение для операторов (`player is not op`)" : "non-OP filter (`player is not op`)");
    if (spec.holdingItem) partsDesc.push(ru ? "проверку предмета `" + spec.holdingItem + "` в руке" : "held item check (`" + spec.holdingItem + "`)");
    if (spec.cooldown) partsDesc.push(ru ? "персональный кулдаун `" + spec.cooldown.val + " " + spec.cooldown.unit + "` через временную переменную `{-cd...}`" : "per-player `" + spec.cooldown.val + " " + spec.cooldown.unit + "` cooldown");
    if (spec.cancelEvent) partsDesc.push(ru ? "отмену ванильного действия (`cancel event`)" : "`cancel event` guard");

    var summary = ru
      ? "Собрал под ваш запрос готовый `.sc` скрипт, объединяющий " + partsDesc.join(", ") + ". Вы можете скопировать его в Studio (`F3 + ~`) или написать ниже, что ещё добавить (например: *«добавь звук и партиклы»* или *«сделай кд 10 секунд»*):"
      : "Synthesized a custom `.sc` script combining " + partsDesc.join(", ") + ". Paste it into Studio (`F3 + ~`) or reply below to refine it (e.g. *\"also add sound and particles\"*):";

    return {
      title: (spec.cmdName || "generated") + ".sc",
      lang: "sc",
      summary: summary,
      code: lines.join("\n")
    };
  }

  // Извлекает плейсхолдеры вида %victim%, %block%, %args% из текста описания карточки для справочных вопросов
  function extractPlaceholdersFromDesc(desc) {
    var out = [], re = /%[a-z0-9_:-]+%/gi, m;
    while ((m = re.exec(desc))) {
      if (out.indexOf(m[0]) < 0) out.push(m[0]);
    }
    return out;
  }

  function generateSmartAnswer(question) {
    ensureIndex();
    var ru = SC.lang === "ru";
    var qNorm = norm(question);
    var hits = SC.Search.searchEntries(question, { withScores: true }).slice(0, 5).map(function (h) { return h.entry; });
    var exHits = SC.Search.searchExamples(question, 2);

    // Проверяем: это вопрос «как устроено / какие плейсхолдеры / почему» ИЛИ запрос на написание скрипта?
    var isPureReferenceQ = /^(почему|зачем|чем\s+отлич|какие\s+(?:есть\s+)?(?:плейсхолдер|переменн|опци|параметр|анимац|аргумент)|что\s+такое|что\s+делает|где\s+лежит|где\s+находит|why\s+|what\s+(?:placeholders|options|is|does)|difference\s+between)/.test(qNorm);

    var spec = !isPureReferenceQ ? parseScriptIntent(question, aiSession.lastSpec) : null;

    if (spec && (spec.kind || spec.trigger || spec.actions.length >= 1)) {
      aiSession.lastSpec = spec;
      aiSession.lastQuestion = question;
      var compiled = compileSpecToScript(spec);
      return {
        text: compiled.summary,
        code: compiled.code,
        codeTitle: compiled.title,
        codeLang: compiled.lang,
        refs: hits.slice(0, 4),
        exRefs: exHits
      };
    }

    // Справочно-аналитический режим (объясняет точные варианты синтаксиса, плейсхолдеры и нюансы из базы знаний)
    if (hits.length) {
      var top = hits[0];
      var phs = extractPlaceholdersFromDesc(SC.tr(top.desc));
      var synVariants = top.syntax.slice(0, 4).map(function (s) {
        return "• `" + SC.localizeSyntax(s).split("\n")[0] + "`";
      }).join("\n");
      var firstPara = SC.tr(top.desc).split(/\n+/)[0];
      var phNote = phs.length
        ? ("\n\n" + (ru ? "**Доступные плейсхолдеры:** " : "**Available placeholders:** ") + phs.map(function (p) { return "`" + p + "`"; }).join(", "))
        : "";
      var bodyText = "**" + SC.tr(top.name) + "** — " + firstPara + "\n\n" +
        (ru ? "**Варианты записи:**\n" : "**Syntax forms:**\n") + synVariants + phNote;

      return {
        text: bodyText,
        code: SC.localizeCode(top.example),
        codeTitle: top.category === "config" ? "scriptcraft/config.toml" : (top.id.replace(/^[a-z]+-/, "") + ".sc"),
        codeLang: top.category === "config" ? "toml" : "sc",
        refs: hits.slice(0, 4),
        exRefs: exHits
      };
    }

    return {
      text: ru
        ? "Опишите задачу чуть конкретнее — я умею собирать полноценные скрипты из нескольких условий и действий! Например:\n• *«при первом входе выдать железный меч, 16 хлеба и титул»*\n• *«запретить ломать блоки в мире lobby кроме оп»*\n• *«меню магазина /shop с покупкой меча за 100 монет»*\n• *«лкм палкой ифрита пускает партиклы огня со звуком и кд 5 сек»*"
        : "Describe the mechanic you'd like to build — I can compose multi-step scripts from events, conditions, cooldowns, items, and UI! For example:\n• *\"on first join give iron sword, 16 bread and welcome title\"*\n• *\"prevent breaking blocks in world lobby unless op\"*\n• *\"/shop GUI menu buying diamond sword for 100 coins\"*\n• *\"left click with blaze rod spawns flame particles with 5s cooldown\"*",
      code: "",
      codeTitle: "",
      codeLang: "sc",
      refs: [],
      exRefs: []
    };
  }

  // Опциональный внешний API (Gemini / OpenAI / Ollama) с подачей RAG-документации
  function callExternalLlm(question, cfg) {
    ensureIndex();
    var hits = SC.Search.searchEntries(question, { withScores: true }).slice(0, 6).map(function (h) { return h.entry; });
    var exHits = SC.Search.searchExamples(question, 2);
    var ragDocs = hits.map(function (e) {
      return "### " + SC.tr(e.name) + " (id: " + e.id + ")\nSyntax:\n" + e.syntax.join("\n") +
        "\nDescription: " + SC.tr(e.desc) + "\nExample:\n" + SC.localizeCode(e.example);
    }).join("\n\n---\n\n");

    var sysPrompt = "You are the official ScriptCraft v" + SC.ver() + " Assistant for Minecraft Forge 1.20.1.\n" +
      "ScriptCraft uses indentation-based Skript-like .sc syntax (tabs, NEVER JavaScript!). Strictly use ONLY the documented ScriptCraft constructs below.\n" +
      "Reply concisely in " + (SC.lang === "ru" ? "Russian" : "English") + " with a complete ```sc code block.\n\n" + ragDocs;

    if (cfg.provider === "gemini") {
      var gemUrl = "https://generativelanguage.googleapis.com/v1beta/models/" + encodeURIComponent(cfg.model || "gemini-2.5-flash") + ":generateContent?key=" + encodeURIComponent(cfg.apiKey);
      return fetch(gemUrl, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          system_instruction: { parts: [{ text: sysPrompt }] },
          contents: [{ role: "user", parts: [{ text: question }] }]
        })
      }).then(function (r) { return r.json(); }).then(function (data) {
        if (data.error) throw new Error(data.error.message || "Gemini API error");
        var parts = (((data.candidates || [])[0] || {}).content || {}).parts;
        return formatLlmResponse(parts && parts[0] ? parts[0].text : "", hits.slice(0, 4), exHits);
      });
    }

    var headers = { "Content-Type": "application/json" };
    if (cfg.apiKey) headers.Authorization = "Bearer " + cfg.apiKey;
    return fetch(cfg.endpoint || "https://api.openai.com/v1/chat/completions", {
      method: "POST",
      headers: headers,
      body: JSON.stringify({
        model: cfg.model || "gpt-4o-mini",
        messages: [{ role: "system", content: sysPrompt }, { role: "user", content: question }],
        temperature: 0.25
      })
    }).then(function (r) { return r.json(); }).then(function (data) {
      if (data.error) throw new Error(data.error.message || "API error");
      var raw = (((data.choices || [])[0] || {}).message || {}).content || "";
      return formatLlmResponse(raw, hits.slice(0, 4), exHits);
    });
  }

  function formatLlmResponse(rawMarkdown, refs, exRefs) {
    var code = "";
    var text = String(rawMarkdown || "").replace(/```(?:sc|skript|toml|yaml)?\s*\n([\s\S]*?)```/g, function (_, c) {
      if (!code) code = c.trim();
      return "";
    }).trim();
    return {
      text: text || (SC.lang === "ru" ? "Готовый скрипт:" : "Generated script:"),
      code: code,
      codeTitle: "ai_script.sc",
      codeLang: "sc",
      refs: refs || [],
      exRefs: exRefs || []
    };
  }

  function renderRichMarkdown(md) {
    return String(md || "").split(/\n+/).filter(Boolean).map(function (line) {
      var trimmed = line.trim();
      if (/^[•\-]\s+/.test(trimmed)) {
        return '<div class="ai-bullet">' + SC.inline(trimmed.replace(/^[•\-]\s+/, "• ")) + "</div>";
      }
      return "<p>" + SC.inline(trimmed) + "</p>";
    }).join("");
  }

  function uiText(ruStr, enStr) {
    return SC.lang === "ru" ? ruStr : enStr;
  }

  var modalEl = null, messagesEl = null, inputEl = null, settingsEl = null;

  function ensureAiModal() {
    if (modalEl) return;
    modalEl = document.createElement("div");
    modalEl.className = "ai-modal";
    modalEl.id = "sc-ai-modal";
    modalEl.setAttribute("role", "dialog");
    modalEl.setAttribute("aria-modal", "true");
    modalEl.innerHTML =
      '<div class="ai-backdrop" data-ai-close="1"></div>' +
      '<div class="ai-panel">' +
      '  <div class="ai-head">' +
      '    <div class="ai-head-title">' +
      '      <span class="ai-spark">✦</span>' +
      '      <div><strong id="ai-title"></strong><small id="ai-sub"></small></div>' +
      '    </div>' +
      '    <div class="ai-head-actions">' +
      '      <button type="button" class="btn" id="ai-reset-btn" title="New dialog">↺</button>' +
      '      <button type="button" class="btn ai-cfg-btn" id="ai-cfg-toggle" title="Engine Settings">⚙</button>' +
      '      <button type="button" class="btn" data-ai-close="1" aria-label="Close">✕</button>' +
      '    </div>' +
      '  </div>' +
      '  <div class="ai-settings" id="ai-settings" hidden>' +
      '    <div class="ai-cfg-row">' +
      '      <label id="ai-lbl-mode"></label>' +
      '      <select id="ai-provider">' +
      '        <option value="builtin">⚡ ScriptCraft Compositional Engine v3 (Offline / Instant)</option>' +
      '        <option value="gemini">✦ Google Gemini API + RAG</option>' +
      '        <option value="openai">◈ OpenAI / OpenRouter / Ollama + RAG</option>' +
      '      </select>' +
      '    </div>' +
      '    <div class="ai-cfg-ext" id="ai-cfg-ext" hidden>' +
      '      <input type="text" id="ai-endpoint" placeholder="https://api.openai.com/v1/chat/completions">' +
      '      <div class="ai-cfg-2col">' +
      '        <input type="text" id="ai-model" placeholder="Model (e.g. gemini-2.5-flash / gpt-4o-mini)">' +
      '        <input type="password" id="ai-key" placeholder="API Key (localStorage)">' +
      '      </div>' +
      '      <div class="ai-cfg-foot"><small id="ai-cfg-hint"></small><button type="button" class="btn primary" id="ai-cfg-save">OK</button></div>' +
      '    </div>' +
      '  </div>' +
      '  <div class="ai-body" id="ai-messages"></div>' +
      '  <form class="ai-foot" id="ai-form">' +
      '    <input type="text" id="ai-input" autocomplete="off">' +
      '    <button type="submit" class="btn primary" id="ai-send"></button>' +
      '  </form>' +
      '</div>';
    document.body.appendChild(modalEl);

    messagesEl = document.getElementById("ai-messages");
    inputEl = document.getElementById("ai-input");
    settingsEl = document.getElementById("ai-settings");

    var provSel = document.getElementById("ai-provider");
    var extBox = document.getElementById("ai-cfg-ext");
    var endInp = document.getElementById("ai-endpoint");
    var modInp = document.getElementById("ai-model");
    var keyInp = document.getElementById("ai-key");

    var cfg = loadAiConfig();
    provSel.value = cfg.provider || "builtin";
    endInp.value = cfg.endpoint || "https://api.openai.com/v1/chat/completions";
    modInp.value = cfg.model || (cfg.provider === "gemini" ? "gemini-2.5-flash" : "gpt-4o-mini");
    keyInp.value = cfg.apiKey || "";

    function syncExtVis() {
      var p = provSel.value;
      extBox.hidden = p === "builtin";
      endInp.style.display = p === "openai" ? "" : "none";
    }
    syncExtVis();
    provSel.addEventListener("change", function () {
      syncExtVis();
      saveAiConfig({ provider: provSel.value, endpoint: endInp.value.trim(), model: modInp.value.trim(), apiKey: keyInp.value.trim() });
      refreshAiLabels();
    });
    document.getElementById("ai-cfg-toggle").addEventListener("click", function () { settingsEl.hidden = !settingsEl.hidden; });
    document.getElementById("ai-cfg-save").addEventListener("click", function () {
      saveAiConfig({ provider: provSel.value, endpoint: endInp.value.trim(), model: modInp.value.trim(), apiKey: keyInp.value.trim() });
      settingsEl.hidden = true;
      refreshAiLabels();
    });
    document.getElementById("ai-reset-btn").addEventListener("click", function () {
      aiSession.lastSpec = null;
      messagesEl.innerHTML = "";
      inputEl.focus();
    });

    modalEl.addEventListener("click", function (ev) {
      if (ev.target.closest("[data-ai-close]")) { SC.AI.close(); return; }
      var refLink = ev.target.closest("a[data-ai-jump]");
      if (refLink && typeof window.SC_JUMP_ENTRY === "function" && location.pathname.indexOf("examples.html") < 0 && location.pathname.indexOf("start.html") < 0) {
        ev.preventDefault();
        var id = refLink.getAttribute("data-ai-jump");
        SC.AI.close();
        history.replaceState(null, "", "#" + id);
        window.SC_JUMP_ENTRY(id, true);
      }
    });

    document.getElementById("ai-form").addEventListener("submit", function (ev) {
      ev.preventDefault();
      var val = inputEl.value.trim();
      if (!val) return;
      inputEl.value = "";
      SC.AI.ask(val);
    });

    refreshAiLabels();
    document.addEventListener("sc:lang", refreshAiLabels);
  }

  function refreshAiLabels() {
    if (!modalEl) return;
    var cfg = loadAiConfig();
    document.getElementById("ai-title").textContent = uiText("ИИ-генератор скриптов ScriptCraft", "ScriptCraft AI Script Synthesizer");
    document.getElementById("ai-sub").textContent = cfg.provider === "builtin"
      ? uiText("Композиционный синтезатор кода v3 · понимает условия, предметы, GUI, HUD и доработки", "Compositional .sc synthesizer v3 · understands events, conditions, items, GUI/HUD & follow-ups")
      : (cfg.provider.toUpperCase() + " + ScriptCraft RAG");
    document.getElementById("ai-lbl-mode").textContent = uiText("Движок:", "Engine:");
    document.getElementById("ai-cfg-hint").textContent = uiText(
      "По умолчанию работает встроенный синтезатор (без ключей). При желании можно подключить Gemini / OpenAI / Ollama.",
      "Built-in synthesizer works offline with zero keys. Optionally connect Gemini / OpenAI / Ollama."
    );
    inputEl.placeholder = uiText(
      "Уточните скрипт (например: «добавь сюда кд 10 сек и звук») или задайте новый запрос…",
      "Refine the script (e.g. \"also add a 10s cooldown and sound\") or ask a new question…"
    );
    document.getElementById("ai-send").textContent = uiText("Собрать →", "Generate →");
  }

  function appendAnswerBubble(ans) {
    var refsHtml = "";
    if ((ans.refs && ans.refs.length) || (ans.exRefs && ans.exRefs.length)) {
      refsHtml = '<div class="ai-refs"><span>' + uiText("Использованный синтаксис:", "Related syntax:") + "</span>" +
        (ans.refs || []).map(function (e) {
          return '<a class="ai-ref-pill" href="index.html#' + SC.esc(e.id) + '" data-ai-jump="' + SC.esc(e.id) + '">' +
            SC.esc(SC.tr(e.name)) + " →</a>";
        }).join("") +
        (ans.exRefs || []).map(function (ex) {
          return '<a class="ai-ref-pill is-ex" href="examples.html#' + SC.esc(ex.id) + '">▣ ' +
            SC.esc(SC.tr(ex.title)) + "</a>";
        }).join("") +
        "</div>";
    }
    var msg = document.createElement("div");
    msg.className = "ai-msg ai-msg-bot";
    msg.innerHTML =
      '<div class="ai-msg-text">' + renderRichMarkdown(ans.text) + "</div>" +
      (ans.code ? SC.codeBlock(ans.code, ans.codeLang || "sc", ans.codeTitle || "script.sc") : "") +
      refsHtml;
    messagesEl.appendChild(msg);
    messagesEl.scrollTop = messagesEl.scrollHeight;
  }

  SC.AI = {
    open: function (initialPrompt) {
      ensureAiModal();
      modalEl.classList.add("open");
      document.documentElement.classList.add("ai-open");
      if (initialPrompt && String(initialPrompt).trim()) {
        aiSession.lastSpec = null; // Новый запрос из строки поиска начинает чистую сборку
        messagesEl.innerHTML = "";
        SC.AI.ask(String(initialPrompt).trim());
      }
      setTimeout(function () { if (inputEl) inputEl.focus(); }, 40);
    },
    close: function () {
      if (!modalEl) return;
      modalEl.classList.remove("open");
      document.documentElement.classList.remove("ai-open");
    },
    ask: function (question) {
      ensureAiModal();
      if (!modalEl.classList.contains("open")) modalEl.classList.add("open");
      var userBubble = document.createElement("div");
      userBubble.className = "ai-msg ai-msg-user";
      userBubble.textContent = question;
      messagesEl.appendChild(userBubble);
      messagesEl.scrollTop = messagesEl.scrollHeight;

      var cfg = loadAiConfig();
      if (cfg.provider !== "builtin" && (cfg.apiKey || (cfg.endpoint && cfg.endpoint.indexOf("localhost") >= 0))) {
        var waitBubble = document.createElement("div");
        waitBubble.className = "ai-msg ai-msg-bot ai-wait";
        waitBubble.textContent = uiText("✦ Собираю скрипт…", "✦ Synthesizing script…");
        messagesEl.appendChild(waitBubble);
        messagesEl.scrollTop = messagesEl.scrollHeight;
        callExternalLlm(question, cfg).then(function (ans) {
          if (waitBubble.parentNode) waitBubble.parentNode.removeChild(waitBubble);
          appendAnswerBubble(ans);
        }, function (err) {
          if (waitBubble.parentNode) waitBubble.parentNode.removeChild(waitBubble);
          var fb = generateSmartAnswer(question);
          fb.text = "⚠ *" + (err.message || err) + "*\n\n" + fb.text;
          appendAnswerBubble(fb);
        });
        return;
      }
      appendAnswerBubble(generateSmartAnswer(question));
    }
  };

  /* ==========================================================================
   * ЖИВОЕ ПРЕДЛОЖЕНИЕ ИИ И СТРОЧЕК ПРЯМО В ПОИСКЕ ПОСЛЕ ВВОДА (БЕЗ ОТДЕЛЬНОЙ КНОПКИ!)
   * ========================================================================== */
  function attachSearchSuggestPopover() {
    var searchWrap = document.querySelector(".search-wrap");
    var qInput = document.getElementById("q") || document.getElementById("ex-q") || document.getElementById("start-q");
    if (!searchWrap || !qInput) return;

    // Используем уже существующий #start-search-pop на start.html либо создаём единый .search-pop под строкой поиска
    var pop = document.getElementById("start-search-pop") || searchWrap.querySelector(".search-pop");
    if (!pop) {
      pop = document.createElement("div");
      pop.className = "search-pop";
      pop.id = "global-search-pop";
      searchWrap.appendChild(pop);
    }

    var debounceTimer = null;

    function renderSuggest() {
      var val = qInput.value.trim();
      if (val.length < 2 || document.activeElement !== qInput) {
        pop.classList.remove("open");
        return;
      }
      var topEntries = SC.Search.searchEntries(val).slice(0, 4);
      var lineItemsHtml = topEntries.map(function (e) {
        var bestLines = SC.Search.matchedSyntaxLines(e, val, 1);
        var codeLn = SC.Search.matchedCodeLine(e, val);
        var shownLine = bestLines[0] || SC.localizeSyntax(e.syntax[0]);
        return '<a class="search-pop-item" href="index.html#' + SC.esc(e.id) + '" data-pop-jump="' + SC.esc(e.id) + '">' +
          '<div class="sp-line-wrap">' +
          '  <strong>' + SC.Search.highlight(SC.tr(e.name), val) + '</strong>' +
          '  <code>' + SC.Search.highlight(shownLine, val) + '</code>' +
          (codeLn && norm(codeLn) !== norm(shownLine) ? '<code class="sp-ex-line">↳ ' + SC.Search.highlight(codeLn, val) + "</code>" : "") +
          "</div>" +
          '<span class="badge c-' + e.category + '">' + SC.esc(e.category) + "</span></a>";
      }).join("");

      var aiTitle = uiText('Спросить ИИ: «' + val + '»', 'Ask AI: “' + val + '”');
      var aiHint = uiText("Собрать готовый .sc скрипт и разбор по вашему запросу", "Synthesize a ready-to-run .sc script for this query");

      // Предложение нейросети показываем прямо внутри выпадающей подсказки поиска после ввода!
      pop.innerHTML =
        '<button type="button" class="search-pop-item search-pop-ai" data-pop-ai="' + SC.esc(val) + '">' +
        '  <div class="sp-ai-left"><span class="ai-spark">✦</span>' +
        '    <div><strong>' + SC.esc(aiTitle) + '</strong><small>' + SC.esc(aiHint) + "</small></div>" +
        "  </div>" +
        '  <kbd class="sp-ai-kbd">Enter ↵</kbd>' +
        "</button>" +
        lineItemsHtml;

      pop.classList.add("open");
    }

    qInput.addEventListener("input", function () {
      clearTimeout(debounceTimer);
      if (qInput.value.trim().length < 2) {
        pop.classList.remove("open");
        return;
      }
      // Лёгкая задержка 140мс после ввода, чтобы предложение ИИ появлялось плавно как подсказка после набора
      debounceTimer = setTimeout(renderSuggest, 140);
    });

    qInput.addEventListener("focus", function () {
      if (qInput.value.trim().length >= 2) renderSuggest();
    });

    qInput.addEventListener("keydown", function (ev) {
      if (ev.key === "Escape" && pop.classList.contains("open")) {
        ev.stopPropagation();
        pop.classList.remove("open");
        return;
      }
      if (ev.key === "Enter" && qInput.value.trim().length >= 2) {
        ev.preventDefault();
        pop.classList.remove("open");
        SC.AI.open(qInput.value.trim());
      }
    });

    pop.addEventListener("click", function (ev) {
      var aiBtn = ev.target.closest("button[data-pop-ai]");
      if (aiBtn) {
        ev.preventDefault();
        pop.classList.remove("open");
        SC.AI.open(aiBtn.getAttribute("data-pop-ai"));
        return;
      }
      var jumpA = ev.target.closest("a[data-pop-jump]");
      if (jumpA && typeof window.SC_JUMP_ENTRY === "function" && location.pathname.indexOf("examples.html") < 0 && location.pathname.indexOf("start.html") < 0) {
        ev.preventDefault();
        var id = jumpA.getAttribute("data-pop-jump");
        pop.classList.remove("open");
        history.replaceState(null, "", "#" + id);
        window.SC_JUMP_ENTRY(id, true);
      }
    });

    document.addEventListener("click", function (ev) {
      if (!ev.target.closest(".search-wrap")) {
        pop.classList.remove("open");
      }
    });

    document.addEventListener("sc:lang", function () {
      if (pop.classList.contains("open")) renderSuggest();
    });
  }

  document.addEventListener("DOMContentLoaded", function () {
    ensureIndex();
    attachSearchSuggestPopover();
    document.addEventListener("keydown", function (ev) {
      if (ev.key === "Escape" && modalEl && modalEl.classList.contains("open")) {
        SC.AI.close();
      }
    });
  });
})();
