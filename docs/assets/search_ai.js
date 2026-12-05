/*
 * ScriptCraft Docs v1.2.4 — Умный поисковый индекс v2 + Встроенный ИИ-помощник (SC.Search & SC.AI).
 *
 * 1) Морфологический стемминг RU/EN, фильтр стоп-слов, граф из 85+ синонимов ScriptCraft/Minecraft,
 *    нечёткий поиск с защитой от опечаток (расстояние Левенштейна), ранжирование BM25-типа и сниппеты.
 * 2) Встроенный локальный ИИ-помощник (RAG + синтез .sc кода без внешних серверов и ключей)
 *    + опциональное подключение внешнего API (Gemini / OpenAI-совместимый / локальный Ollama).
 */
(function () {
  "use strict";
  var SC = (window.SC = window.SC || {});
  var DOCS = (window.SC_DOCS = window.SC_DOCS || {});

  function norm(s) {
    return String(s || "").toLowerCase().replace(/ё/g, "е");
  }

  // Стоп-слова (отфильтровываются в разговорных запросах, но сохраняются, если запрос состоит ТОЛЬКО из них, например "if" или "on")
  var STOP_WORDS = new Set([
    "как", "какой", "какая", "какие", "каком", "где", "когда", "почему", "зачем", "что", "чтобы", "чтоб",
    "это", "эта", "этот", "эти", "этом", "мне", "нам", "мой", "моя", "свой", "свою", "свое", "свои",
    "сделать", "создать", "написать", "добавить", "использовать", "можно", "нужно", "надо", "есть", "ли",
    "при", "для", "про", "без", "под", "над", "через", "после", "перед", "между", "или", "либо", "также",
    "только", "если", "уже", "еще", "все", "всё", "его", "ее", "их", "бы", "же", "не", "ни", "да", "нет",
    "в", "во", "на", "по", "из", "за", "от", "до", "у", "к", "ко", "с", "со", "о", "об", "и", "а", "но",
    "работает", "работать", "помоги", "подскажи", "покажи", "пример", "скрипт", "код",
    "how", "what", "where", "when", "why", "which", "who", "can", "could", "should", "would", "will",
    "do", "does", "did", "make", "create", "write", "add", "use", "get", "way", "want", "need",
    "the", "a", "an", "in", "on", "at", "by", "for", "with", "from", "into", "onto", "of", "to",
    "is", "are", "was", "were", "be", "been", "it", "its", "this", "that", "these", "those",
    "and", "or", "but", "not", "my", "your", "me", "i", "work", "working", "example", "script"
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

  // Двусторонние кластеры синонимов и понятий ScriptCraft / Minecraft (RU <-> EN)
  var SYNONYM_CLUSTERS = [
    ["лкм", "левый", "клик", "удар", "ударить", "атака", "махать", "взмах", "left", "leftclick", "click", "attack", "punch", "hit", "swing"],
    ["пкм", "правый", "нажать", "нажатие", "взаимодействие", "использовать", "зажать", "удержание", "right", "rightclick", "interact", "using", "hold"],
    ["приключение", "адвенчур", "гм", "гм2", "выживание", "креатив", "творческий", "наблюдатель", "спектатор", "режим", "adventure", "survival", "creative", "spectator", "gamemode"],
    ["приоритет", "замена", "заменить", "перехват", "переопределить", "ванильная", "ванильный", "чужая", "конфликт", "priority", "override", "replace", "commandoverridepriority", "vanilla"],
    ["команда", "команды", "алиас", "синоним", "аргумент", "таб", "автодополнение", "подсказки", "command", "aliases", "arg", "args", "tab", "complete", "completions"],
    ["скин", "скины", "одежда", "костюм", "форма", "плащ", "элитры", "стив", "алекс", "прозрачный", "свечение", "слои", "skin", "skins", "layer", "layers", "cape", "steve", "alex", "slim", "wide", "translucent", "glow"],
    ["гуи", "меню", "экран", "окно", "интерфейс", "магазин", "кнопка", "слот", "список", "поле", "ввод", "ползунок", "тумблер", "переключатель", "gui", "screen", "menu", "button", "slot", "list", "input", "slider", "toggle"],
    ["хад", "оверлей", "полоска", "бар", "здоровье", "хп", "прицел", "хитмаркер", "виньетка", "вейпоинт", "метка", "маркер", "текст", "hud", "overlay", "bar", "crosshair", "hitmarker", "vignette", "waypoint", "anchor"],
    ["моб", "мобы", "босс", "сущность", "энтити", "модель", "моделька", "блокбенч", "гекколиб", "турель", "яйцо", "призыв", "mob", "boss", "entity", "entities", "geo", "geckolib", "blockbench", "turret", "spawn_egg", "summon"],
    ["нпс", "житель", "бот", "торговец", "персонаж", "манекен", "диалог", "npc", "npcs", "fake"],
    ["анимация", "анимации", "эмоция", "эмоции", "плавно", "появление", "вылет", "длительность", "animation", "animate", "emote", "playeranimator", "enter_anim", "hover_anim", "idle_anim", "easing"],
    ["предмет", "вещь", "оружие", "меч", "пушка", "броня", "шлем", "нагрудник", "поножи", "ботинки", "еда", "напиток", "зелье", "item", "weapon", "armor", "helmet", "chestplate", "leggings", "boots", "food", "drink", "consume"],
    ["вкладка", "категория", "таба", "креативменю", "tab", "creative", "define tab"],
    ["блок", "блоки", "полу-блок", "плита", "ступеньки", "лестница", "забор", "стена", "дверь", "люк", "поворот", "свет", "block", "slab", "stairs", "fence", "wall", "door", "trapdoor", "facing", "light"],
    ["хитбокс", "коллизия", "границы", "размер", "твердый", "проходимый", "hitbox", "auto_hitbox", "collision", "shape", "solid"],
    ["камера", "катсцена", "пролет", "тряска", "зум", "затемнение", "вспышка", "рука", "camera", "cutscene", "shake", "fov", "fade", "flash", "spline"],
    ["поводок", "веревка", "цепь", "наручники", "привязать", "отвязать", "leash", "unleash", "tether"],
    ["аттач", "проп", "аксессуар", "рюкзак", "крылья", "кость", "кости", "prop", "attach", "detach", "bone"],
    ["звук", "звуки", "музыка", "аудио", "огг", "громкость", "тон", "sound", "ogg", "audio", "volume", "pitch"],
    ["частицы", "партиклы", "луч", "круг", "сфера", "эффект", "particle", "particles", "ring", "beam", "effect"],
    ["переменная", "переменные", "список", "массив", "сохранение", "временная", "глобальная", "variable", "variables", "set", "add", "delete", "list", "temporary"],
    ["таймер", "задержка", "пауза", "подождать", "ждать", "цикл", "повтор", "секунда", "тик", "кулдаун", "кд", "откат", "wait", "every", "loop", "while", "seconds", "ticks", "cooldown"],
    ["урон", "дамаг", "смерть", "убийство", "лечение", "хил", "голод", "опыт", "damage", "hurt", "death", "kill", "heal", "feed", "xp"],
    ["телепорт", "тп", "локация", "координаты", "мир", "измерение", "спавн", "вектор", "толчок", "рывок", "teleport", "tp", "location", "world", "dimension", "vector", "push", "velocity"],
    ["студия", "редактор", "проводник", "замок", "блокировка", "доступ", "копирование", "профайлер", "журнал", "история", "studio", "lock", "locks", "liveedit", "profiler", "journal", "history"],
    ["конфиг", "настройки", "файл", "ресурсы", "ресурспак", "кэш", "миксин", "config", "toml", "resources", "sync", "cache", "mixin"],
    ["нбт", "тег", "теги", "данные", "метa", "зачарование", "прочность", "лор", "описание", "nbt", "tag", "lore", "enchant", "unbreakable", "custommodeldata"],
    ["скорборд", "таблица", "боссбар", "титул", "экшенбар", "чат", "сообщение", "тост", "уведомление", "scoreboard", "sidebar", "bossbar", "title", "subtitle", "actionbar", "toast", "send", "broadcast"],
    ["права", "пермишен", "оп", "оператор", "группа", "лакпермс", "permission", "op", "luckperms", "group"]
  ];

  var SYN_MAP = {};
  SYNONYM_CLUSTERS.forEach(function (group) {
    var stems = [];
    group.forEach(function (w) {
      w.split(/\s+/).forEach(function (tok) {
        var st = stem(tok);
        if (st && stems.indexOf(st) < 0) stems.push(st);
      });
    });
    group.forEach(function (w) {
      w.split(/\s+/).forEach(function (tok) {
        var k1 = norm(tok);
        var k2 = stem(tok);
        if (!SYN_MAP[k1]) SYN_MAP[k1] = [];
        if (!SYN_MAP[k2]) SYN_MAP[k2] = [];
        stems.forEach(function (s) {
          if (SYN_MAP[k1].indexOf(s) < 0) SYN_MAP[k1].push(s);
          if (SYN_MAP[k2].indexOf(s) < 0) SYN_MAP[k2].push(s);
        });
      });
    });
  });

  function tokenize(text) {
    return norm(text)
      .replace(/[`"'«»()\[\]{}<>,.;:!?|\\/+*=~^]+/g, " ")
      .split(/\s+/)
      .filter(function (w) { return w.length >= 1; });
  }

  function parseQuery(rawQuery) {
    var clean = norm(rawQuery).trim();
    if (!clean) return { raw: "", words: [], concepts: [], allTerms: [], isQuestion: false };
    var isQ = clean.indexOf("?") >= 0 || /^(как|почему|зачем|можно|где|сделай|напиши|помоги|что|how|why|can|where|write|make|create|help)\b/.test(clean);
    var rawTokens = tokenize(clean);
    var filtered = rawTokens.filter(function (w) { return !STOP_WORDS.has(w) && w.length >= 2; });
    if (!filtered.length) filtered = rawTokens.filter(Boolean);

    var concepts = filtered.map(function (w) {
      var st = stem(w);
      var syns = (SYN_MAP[w] || SYN_MAP[st] || []).slice(0, 14);
      return { raw: w, stem: st, syns: syns };
    });

    var allTerms = [];
    concepts.forEach(function (c) {
      if (allTerms.indexOf(c.raw) < 0) allTerms.push(c.raw);
      if (c.stem.length >= 3 && allTerms.indexOf(c.stem) < 0) allTerms.push(c.stem);
    });
    return { raw: clean, words: filtered, concepts: concepts, allTerms: allTerms, isQuestion: isQ || filtered.length >= 4 };
  }

  // Быстрое расстояние Дамерау-Левенштейна с порогом <= 1 (для слов >= 4 букв) или <= 2 (для слов >= 7 букв)
  function withinEditDistance(a, b, maxDist) {
    var la = a.length, lb = b.length;
    if (Math.abs(la - lb) > maxDist) return false;
    var prev = new Array(lb + 1);
    var curr = new Array(lb + 1);
    for (var j = 0; j <= lb; j++) prev[j] = j;
    for (var i = 1; i <= la; i++) {
      curr[0] = i;
      var rowMin = curr[0];
      for (j = 1; j <= lb; j++) {
        var cost = a.charCodeAt(i - 1) === b.charCodeAt(j - 1) ? 0 : 1;
        var val = Math.min(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost);
        curr[j] = val;
        if (val < rowMin) rowMin = val;
      }
      if (rowMin > maxDist) return false;
      var tmp = prev; prev = curr; curr = tmp;
    }
    return prev[lb] <= maxDist;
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
      var synRaw = e.syntax.join(" ");
      var synRu = DOCS.localizeSyntax ? e.syntax.map(function (s) { return DOCS.localizeSyntax(s, "ru"); }).join(" ") : "";
      var exRu = typeof e.example === "string" ? e.example : ((e.example && e.example.ru) || "");
      var exEn = DOCS.localizeCode ? DOCS.localizeCode(e.example, "en") : ((e.example && e.example.en) || "");

      var nameText = norm([e.id.replace(/-/g, " "), e.name.ru, e.name.en, cat.ru, cat.en].join(" "));
      var synText = norm(synRaw + " " + synRu);
      var descText = norm([e.desc.ru, e.desc.en].join(" "));
      var exText = norm(exRu + " " + exEn);

      var nameWords = tokenize(nameText);
      var synWords = tokenize(synText);
      var descWords = tokenize(descText);

      var stemWeights = {};
      function addStems(words, weight) {
        for (var i = 0; i < words.length; i++) {
          var w = words[i];
          var st = stem(w);
          if (!stemWeights[w] || stemWeights[w] < weight) stemWeights[w] = weight;
          if (st.length >= 2 && (!stemWeights[st] || stemWeights[st] < weight)) stemWeights[st] = weight;
        }
      }
      addStems(nameWords, 18);
      addStems(synWords, 14);
      addStems(descWords, 6);
      addStems(tokenize(exText), 2.5);

      ENTRY_INDEX.push({
        entry: e,
        nameText: nameText,
        synText: synText,
        descText: descText,
        exText: exText,
        stemWeights: stemWeights,
        vocab: Object.keys(stemWeights).filter(function (k) { return k.length >= 4; })
      });
    });

    var rawEx = Array.isArray(DOCS.examples) ? DOCS.examples : ((DOCS.examples && DOCS.examples.items) || []);
    rawEx.forEach(function (x, idx) {
      var blocksText = (x.blocks || []).map(function (b) {
        var r = typeof b.code === "string" ? b.code : ((b.code && b.code.ru) || "");
        var en = DOCS.localizeCode ? DOCS.localizeCode(b.code, "en") : "";
        return (b.title ? b.title.ru + " " + b.title.en : "") + " " + r + " " + en;
      }).join(" ");
      var titleText = norm([x.id.replace(/-/g, " "), x.title.ru, x.title.en].join(" "));
      var introText = norm([x.intro.ru, x.intro.en, ((x.notes && x.notes.ru) || []).join(" "), ((x.notes && x.notes.en) || []).join(" ")].join(" "));
      var codeText = norm(blocksText);
      var sw = {};
      function addW(ws, wt) {
        ws.forEach(function (w) {
          var st = stem(w);
          if (!sw[w] || sw[w] < wt) sw[w] = wt;
          if (st.length >= 2 && (!sw[st] || sw[st] < wt) ) sw[st] = wt;
        });
      }
      addW(tokenize(titleText), 20);
      addW(tokenize(introText), 8);
      addW(tokenize(codeText), 3);
      EXAMPLE_INDEX.push({
        ex: x,
        order: idx,
        titleText: titleText,
        introText: introText,
        codeText: codeText,
        stemWeights: sw,
        vocab: Object.keys(sw).filter(function (k) { return k.length >= 4; })
      });
    });
  }

  function scoreDoc(doc, pq, isExample) {
    if (!pq.concepts.length) return 1;
    var score = 0;
    var matchedConcepts = 0;
    var primaryText = isExample ? doc.titleText : (doc.nameText + " " + doc.synText);
    var bodyText = isExample ? doc.introText : doc.descText;

    // Точное совпадение фразы целиком — огромный бонус
    if (pq.raw.length >= 3) {
      if (primaryText.indexOf(pq.raw) >= 0) score += 65;
      else if (bodyText.indexOf(pq.raw) >= 0) score += 28;
    }

    for (var i = 0; i < pq.concepts.length; i++) {
      var c = pq.concepts[i];
      var best = 0;

      // 1. Прямое совпадение слова или основы (стемма)
      if (doc.stemWeights[c.raw]) best = Math.max(best, doc.stemWeights[c.raw] * 1.15);
      if (doc.stemWeights[c.stem]) best = Math.max(best, doc.stemWeights[c.stem]);

      // 2. Префиксное совпадение в заголовках/синтаксисе/описании
      if (best < 12 && c.stem.length >= 3) {
        if (primaryText.indexOf(c.raw) >= 0 || primaryText.indexOf(c.stem) >= 0) best = Math.max(best, 13);
        else if (bodyText.indexOf(c.stem) >= 0) best = Math.max(best, 5.5);
      }

      // 3. Синонимы из доменного графа ScriptCraft
      if (best < 8 && c.syns.length) {
        for (var s = 0; s < c.syns.length; s++) {
          var syn = c.syns[s];
          var sw = doc.stemWeights[syn];
          if (sw) {
            best = Math.max(best, sw * 0.62);
          } else if (syn.length >= 4 && primaryText.indexOf(syn) >= 0) {
            best = Math.max(best, 7.5);
          }
        }
      }

      // 4. Нечёткий поиск при опечатках (Левенштейн <= 1..2)
      if (best === 0 && c.raw.length >= 4) {
        var maxDist = c.raw.length >= 7 ? 2 : 1;
        for (var v = 0; v < doc.vocab.length; v++) {
          var vw = doc.vocab[v];
          if (withinEditDistance(c.raw, vw, maxDist) || (c.stem.length >= 4 && withinEditDistance(c.stem, vw, 1))) {
            best = Math.max(best, (doc.stemWeights[vw] || 4) * 0.55);
            if (best >= 7) break;
          }
        }
      }

      if (best > 0) {
        matchedConcepts++;
        score += best;
      }
    }

    if (matchedConcepts === 0) return 0;
    var coverage = matchedConcepts / pq.concepts.length;
    // Мягкий порог: при 1-2 словах желательно высокое покрытие, при длинном вопросе достаточно ключевых концептов
    if (pq.concepts.length === 2 && matchedConcepts < 2 && score < 14) return 0;
    if (pq.concepts.length >= 3 && coverage < 0.45 && score < 18) return 0;

    return score * (0.35 + 0.65 * coverage * coverage) + (matchedConcepts === pq.concepts.length ? 16 : 0);
  }

  function highlightTerms(text, rawQuery) {
    var src = String(text || "");
    var pq = typeof rawQuery === "string" ? parseQuery(rawQuery) : rawQuery;
    if (!pq || !pq.allTerms || !pq.allTerms.length) return SC.esc(src);
    var low = norm(src);
    var hits = [];
    pq.allTerms.forEach(function (t) {
      if (!t || t.length < 2) return;
      var at = low.indexOf(t);
      while (at >= 0) {
        var end = at + t.length;
        // Расширяем подсветку до конца текущего слова (чтобы при стемме "команд" подсвечивалось целиком "команда")
        while (end < low.length && /[a-zа-я0-9_-]/.test(low.charAt(end)) && end - at < t.length + 5) end++;
        hits.push([at, end]);
        at = low.indexOf(t, end);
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
    if (!pq || !pq.concepts.length) return "";
    var rawDesc = SC.tr(entry.desc).replace(/\*\*([^*]+)\*\*/g, "$1").replace(/`([^`]+)`/g, "$1");
    var lines = rawDesc.split(/\n+|(?<=[.!?])\s+/).map(function (s) { return s.replace(/^[•\-–—]\s*/, "").trim(); }).filter(Boolean);
    if (!lines.length) return "";
    var bestLine = lines[0], bestScore = -1;
    lines.forEach(function (line) {
      var low = norm(line);
      var s = 0;
      pq.concepts.forEach(function (c) {
        if (low.indexOf(c.raw) >= 0) s += 5;
        else if (c.stem.length >= 3 && low.indexOf(c.stem) >= 0) s += 4;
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
    searchEntries: function (rawQuery, opts) {
      ensureIndex();
      opts = opts || {};
      var pq = parseQuery(rawQuery);
      var anyCat = opts.cats && Object.keys(opts.cats).some(function (k) { return opts.cats[k]; });
      var out = [];
      for (var i = 0; i < ENTRY_INDEX.length; i++) {
        var doc = ENTRY_INDEX[i];
        var e = doc.entry;
        if (anyCat && !opts.cats[e.category]) continue;
        if (opts.onlyNew && e.since !== DOCS.syntax.version) continue;
        var s = pq.concepts.length ? scoreDoc(doc, pq, false) : 1;
        if (s > 0) out.push({ entry: e, score: s });
      }
      out.sort(function (a, b) {
        if (pq.concepts.length && Math.abs(b.score - a.score) > 0.01) return b.score - a.score;
        return (CAT_MAP[a.entry.category].order - CAT_MAP[b.entry.category].order) || (a.entry.order - b.entry.order);
      });
      return opts.withScores ? out : out.map(function (x) { return x.entry; });
    },
    searchExamples: function (rawQuery, limit) {
      ensureIndex();
      var pq = parseQuery(rawQuery);
      if (!pq.concepts.length) {
        return EXAMPLE_INDEX.map(function (d) { return d.ex; }).reverse();
      }
      var out = [];
      for (var i = 0; i < EXAMPLE_INDEX.length; i++) {
        var s = scoreDoc(EXAMPLE_INDEX[i], pq, true);
        if (s > 0) out.push({ ex: EXAMPLE_INDEX[i].ex, score: s, order: EXAMPLE_INDEX[i].order });
      }
      out.sort(function (a, b) { return b.score - a.score || b.order - a.order; });
      var list = out.map(function (x) { return x.ex; });
      return limit ? list.slice(0, limit) : list;
    }
  };

  /* ==========================================================================
   * ВСТРОЕННЫЙ ИИ-ПОМОЩНИК SCRIPTCRAFT (SC.AI)
   * Локальный RAG + синтез готовых .sc скриптов + опциональный LLM API режим
   * ========================================================================== */
  var AI_CONF_KEY = "sc-ai-config";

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

  var PROMPTS = {
    ru: [
      "Как заменить ванильную команду /gamemode на свою?",
      "Напиши способность на ЛКМ с кулдауном (работает в приключении)",
      "Как сделать GUI меню магазина с кнопками и анимацией?",
      "Как установить игроку HD скин по ссылке и слой одежды?",
      "Как создать свой 3D блок с авто-хитбоксом?",
      "Как призвать 3D босса GeckoLib и проиграть анимацию?"
    ],
    en: [
      "How do I override vanilla /gamemode with my own command?",
      "Write a left-click ability with cooldown (works in Adventure mode)",
      "How to build a GUI shop screen with animated buttons?",
      "How to apply an HD skin from a URL plus an outfit layer?",
      "How to define a custom block with auto hitbox?",
      "How to spawn a 3D GeckoLib boss and trigger an animation?"
    ]
  };

  function cleanDescSummary(entry) {
    var raw = SC.tr(entry.desc);
    var first = raw.split(/\n+/)[0] || raw;
    if (first.length > 260) first = first.slice(0, 257).replace(/\s+\S*$/, "") + "…";
    return first;
  }

  // Умный локальный синтезатор ответов и .sc скриптов (работает мгновенно и без интернета/ключей)
  function generateLocalAnswer(question) {
    ensureIndex();
    var ru = SC.lang === "ru";
    var qNorm = norm(question);
    var hits = SC.Search.searchEntries(question, { withScores: true }).slice(0, 5);
    var exHits = SC.Search.searchExamples(question, 2);

    if (!hits.length && !exHits.length) {
      return {
        text: ru
          ? "По этому запросу не нашлось точного совпадения в справочнике. Попробуйте уточнить задачу — например: **«меню с кнопками»**, **«удар ЛКМ в приключении»**, **«заменить команду gamemode»**, **«кастомный скин по ссылке»** или **«таймер каждые 5 секунд»**."
          : "I couldn't find an exact construct matching that phrasing. Try describing what you want to build — e.g. **\"GUI menu with buttons\"**, **\"left click in adventure mode\"**, **\"override gamemode command\"**, **\"custom skin URL\"**, or **\"timer every 5 seconds\"**.",
        code: "",
        codeTitle: "",
        codeLang: "sc",
        refs: [],
        exRefs: []
      };
    }

    var top = hits.map(function (h) { return h.entry; });
    var primary = top[0];
    var byCat = {};
    top.forEach(function (e) { if (!byCat[e.category]) byCat[e.category] = e; });

    var notes = [];
    var synthesizedCode = "";
    var codeLang = primary && primary.category === "config" ? "toml" : "sc";
    var codeTitle = primary ? (codeLang === "toml" ? "scriptcraft/config.toml" : "generated_script.sc") : "script.sc";

    // Специальные доменные подсказки экспертной системы ScriptCraft v1.2.4
    var asksCooldown = /(кулдаун|кд|откат|задержк|раз в|cooldown|delay)/.test(qNorm);
    var asksOverrideCmd = /(приоритет|замен|перехват|ванильн|gamemode|override|priority|vanilla)/.test(qNorm) && /(команд|command|gamemode|tp|give|kill)/.test(qNorm);
    var asksLeftClickAdv = /(лкм|left\s*click|leftclick)/.test(qNorm) && /(приключ|адвенч|гм\s*2|воздух|adventure|air)/.test(qNorm);

    if (asksOverrideCmd) {
      notes.push(ru
        ? "В ScriptCraft `v1.2.4` в `scriptcraft/config.toml` по умолчанию включён высокий приоритет замены команд (`commandOverridePriority = \"high\"`). Любая ваша `command /gamemode:` автоматически перекрывает ванильную команду (а оригинал остаётся доступен через `/minecraft:gamemode` и возвращается при `/sc disable`)."
        : "In ScriptCraft `v1.2.4`, `commandOverridePriority = \"high\"` is enabled by default in `scriptcraft/config.toml`. Any `command /gamemode:` you declare automatically takes priority over vanilla `/gamemode` (while vanilla remains accessible via `/minecraft:gamemode`).");
    }
    if (asksLeftClickAdv) {
      notes.push(ru
        ? "Событие `on left click:` в `v1.2.4` работает во **всех режимах игры**, включая **Приключение (`adventure`)**, а также при клике в воздух (`on left click air:`) и по блокам (`on left click block:`)."
        : "In `v1.2.4`, `on left click:` works reliably in **Adventure mode**, Survival, and Creative — firing on both blocks (`on left click block:`) and empty air (`on left click air:`).");
    }

    // Если в запросе одновременно есть Событие + Эффект + (опционально Кулдаун) — собираем комбинированный .sc скрипт!
    if (asksCooldown && (byCat.events || byCat.structures)) {
      var trig = byCat.events
        ? byCat.events.syntax[0]
        : "on left click:";
      if (trig.indexOf(":") < 0) trig += ":";
      var effLine = ru
        ? "\tsend \"&aСпособность активирована!\" to player\n\tplay sound entity.experience_orb.pickup to player"
        : "\tsend \"&aAbility activated!\" to player\n\tplay sound entity.experience_orb.pickup to player";
      if (byCat.effects && byCat.effects.example) {
        var rawEffEx = SC.localizeCode(byCat.effects.example).split("\n").filter(function (l) { return /^\t[^\t#]/.test(l); });
        if (rawEffEx.length) effLine = rawEffEx.slice(0, 2).join("\n");
      }
      synthesizedCode = (ru ? "# Готовый шаблон с проверкой кулдауна игрока\n" : "# Ready-to-use template with per-player cooldown\n") +
        trig + "\n" +
        "\tif {-cd::%player%} is set:\n" +
        (ru ? "\t\tsend action bar \"&cПодождите перед повторным использованием!\" to player\n" : "\t\tsend action bar \"&cAbility is still on cooldown!\" to player\n") +
        "\t\tstop\n" +
        "\tset {-cd::%player%} to true\n" +
        effLine + "\n" +
        "\twait 3 seconds\n" +
        "\tdelete {-cd::%player%}";
      codeLang = "sc";
      codeTitle = "ability_cooldown.sc";
    } else if (primary) {
      synthesizedCode = SC.localizeCode(primary.example);
      codeTitle = primary.category === "config" ? "scriptcraft/config.toml" : (primary.id.replace(/^[a-z]+-/, "") + ".sc");
    }

    var bullets = top.slice(0, 3).map(function (e) {
      return "• **" + SC.tr(e.name) + "** (`" + SC.localizeSyntax(e.syntax[0]).split("\n")[0] + "`) — " + cleanDescSummary(e);
    });

    var intro = ru
      ? "Вот решение на основе синтаксиса **ScriptCraft v" + SC.ver() + "**:"
      : "Here is how to do this in **ScriptCraft v" + SC.ver() + "**:";

    var fullText = (notes.length ? notes.join("\n\n") + "\n\n" : "") + intro + "\n" + bullets.join("\n");
    return {
      text: fullText,
      code: synthesizedCode,
      codeTitle: codeTitle,
      codeLang: codeLang,
      refs: top.slice(0, 4),
      exRefs: exHits
    };
  }

  // Опциональный вызов внешнего LLM с RAG-контекстом из найденных карточек документации ScriptCraft
  function callExternalLlm(question, cfg) {
    ensureIndex();
    var hits = SC.Search.searchEntries(question, { withScores: true }).slice(0, 6).map(function (h) { return h.entry; });
    var exHits = SC.Search.searchExamples(question, 2);
    var ragDocs = hits.map(function (e) {
      return "### " + SC.tr(e.name) + " (id: " + e.id + ")\nSyntax:\n" + e.syntax.join("\n") +
        "\nDescription: " + SC.tr(e.desc) + "\nExample:\n" + SC.localizeCode(e.example);
    }).join("\n\n---\n\n");

    var sysPrompt = "You are the official ScriptCraft v" + SC.ver() + " Assistant for Minecraft Forge 1.20.1.\n" +
      "IMPORTANT: ScriptCraft uses indentation-based Skript-like .sc syntax (NOT JavaScript!). Always use tabs for indentation and strictly follow ONLY the documented ScriptCraft syntax provided below.\n" +
      "Answer concisely in " + (SC.lang === "ru" ? "Russian" : "English") + " and include a complete ```sc code block.\n\n" +
      "=== SCRIPTCRAFT DOCUMENTATION CONTEXT ===\n" + ragDocs;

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
        var txt = (((data.candidates || [])[0] || {}).content || {}).parts;
        var raw = txt && txt[0] ? txt[0].text : "";
        return formatLlmResponse(raw, hits.slice(0, 4), exHits);
      });
    }

    var headers = { "Content-Type": "application/json" };
    if (cfg.apiKey) headers.Authorization = "Bearer " + cfg.apiKey;
    return fetch(cfg.endpoint || "https://api.openai.com/v1/chat/completions", {
      method: "POST",
      headers: headers,
      body: JSON.stringify({
        model: cfg.model || "gpt-4o-mini",
        messages: [
          { role: "system", content: sysPrompt },
          { role: "user", content: question }
        ],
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

  var modalEl = null;
  var messagesEl = null;
  var inputEl = null;
  var settingsEl = null;

  function uiText(ruStr, enStr) {
    return SC.lang === "ru" ? ruStr : enStr;
  }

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
      '      <button type="button" class="btn ai-cfg-btn" id="ai-cfg-toggle" title="AI Engine Settings">⚙</button>' +
      '      <button type="button" class="btn" data-ai-close="1" aria-label="Close">✕</button>' +
      '    </div>' +
      '  </div>' +
      '  <div class="ai-settings" id="ai-settings" hidden>' +
      '    <div class="ai-cfg-row">' +
      '      <label id="ai-lbl-mode"></label>' +
      '      <select id="ai-provider">' +
      '        <option value="builtin">⚡ Built-in ScriptCraft Engine (Offline / Instant)</option>' +
      '        <option value="gemini">✦ Google Gemini API (RAG)</option>' +
      '        <option value="openai">◈ OpenAI / OpenRouter / Ollama (RAG)</option>' +
      '      </select>' +
      '    </div>' +
      '    <div class="ai-cfg-ext" id="ai-cfg-ext" hidden>' +
      '      <input type="text" id="ai-endpoint" placeholder="https://api.openai.com/v1/chat/completions">' +
      '      <div class="ai-cfg-2col">' +
      '        <input type="text" id="ai-model" placeholder="Model (e.g. gemini-2.5-flash / gpt-4o-mini)">' +
      '        <input type="password" id="ai-key" placeholder="API Key (stored locally)">' +
      '      </div>' +
      '      <div class="ai-cfg-foot"><small id="ai-cfg-hint"></small><button type="button" class="btn primary" id="ai-cfg-save">OK</button></div>' +
      '    </div>' +
      '  </div>' +
      '  <div class="ai-body" id="ai-messages"></div>' +
      '  <div class="ai-chips" id="ai-chips"></div>' +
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
      if (p === "gemini" && (!modInp.value || modInp.value === "gpt-4o-mini")) modInp.value = "gemini-2.5-flash";
      if (p === "openai" && (!modInp.value || modInp.value === "gemini-2.5-flash")) modInp.value = "gpt-4o-mini";
    }
    syncExtVis();
    provSel.addEventListener("change", function () {
      syncExtVis();
      saveAiConfig({ provider: provSel.value, endpoint: endInp.value.trim(), model: modInp.value.trim(), apiKey: keyInp.value.trim() });
      refreshAiLabels();
    });

    document.getElementById("ai-cfg-toggle").addEventListener("click", function () {
      settingsEl.hidden = !settingsEl.hidden;
    });
    document.getElementById("ai-cfg-save").addEventListener("click", function () {
      saveAiConfig({ provider: provSel.value, endpoint: endInp.value.trim(), model: modInp.value.trim(), apiKey: keyInp.value.trim() });
      settingsEl.hidden = true;
      refreshAiLabels();
    });

    modalEl.addEventListener("click", function (ev) {
      if (ev.target.closest("[data-ai-close]")) {
        SC.AI.close();
        return;
      }
      var chip = ev.target.closest("button[data-ai-prompt]");
      if (chip) {
        SC.AI.ask(chip.getAttribute("data-ai-prompt"));
        return;
      }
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
    renderWelcomeMessage();
    document.addEventListener("sc:lang", function () {
      refreshAiLabels();
      if (messagesEl && messagesEl.children.length <= 1) renderWelcomeMessage();
    });
  }

  function refreshAiLabels() {
    if (!modalEl) return;
    var cfg = loadAiConfig();
    var modeBadge = cfg.provider === "builtin"
      ? uiText("Встроенный движок · работает оффлайн по всей базе v" + SC.ver(), "Built-in RAG engine · works offline across all v" + SC.ver() + " docs")
      : (cfg.provider.toUpperCase() + " + ScriptCraft RAG");
    document.getElementById("ai-title").textContent = uiText("ScriptCraft ИИ-помощник", "ScriptCraft AI Assistant");
    document.getElementById("ai-sub").textContent = modeBadge;
    document.getElementById("ai-lbl-mode").textContent = uiText("Режим движка:", "Engine mode:");
    document.getElementById("ai-cfg-hint").textContent = uiText(
      "Ключ хранится только в localStorage вашего браузера. По умолчанию работает встроенный оффлайн-движок.",
      "API key stays in your browser localStorage only. Built-in offline engine works with zero setup."
    );
    inputEl.placeholder = uiText(
      "Опишите задачу на русском или английском (например: как выдать скин по ссылке)…",
      "Ask any question or describe a script to generate…"
    );
    document.getElementById("ai-send").textContent = uiText("Спросить →", "Ask →");

    var chipsEl = document.getElementById("ai-chips");
    chipsEl.innerHTML = (PROMPTS[SC.lang] || PROMPTS.en).map(function (p) {
      return '<button type="button" class="ai-chip" data-ai-prompt="' + SC.esc(p) + '">' + SC.esc(p) + "</button>";
    }).join("");
  }

  function renderWelcomeMessage() {
    if (!messagesEl) return;
    messagesEl.innerHTML =
      '<div class="ai-msg ai-msg-bot">' +
      '<div class="ai-msg-text">' +
      (SC.lang === "ru"
        ? "<p>Привет! Я встроенный умный помощник по <b>ScriptCraft v" + SC.ver() + "</b>.</p>" +
          "<p>Напишите своими словами, какую механику, команду, GUI/HUD, 3D-сущность или скин вы хотите сделать — я подберу точный синтаксис, соберу готовый <code>.sc</code> пример и дам ссылки на нужные разделы.</p>"
        : "<p>Hi! I'm the built-in <b>ScriptCraft v" + SC.ver() + "</b> smart assistant.</p>" +
          "<p>Describe what mechanic, command override, GUI/HUD screen, 3D entity, or custom skin you want to build — I'll find the exact constructs and generate a ready-to-paste <code>.sc</code> snippet.</p>") +
      "</div></div>";
  }

  function appendAnswerBubble(ans) {
    var refsHtml = "";
    if ((ans.refs && ans.refs.length) || (ans.exRefs && ans.exRefs.length)) {
      refsHtml = '<div class="ai-refs"><span>' + uiText("Разделы документации:", "Documentation cards:") + "</span>" +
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
      setTimeout(function () { if (inputEl) inputEl.focus(); }, 40);
      if (initialPrompt && String(initialPrompt).trim()) {
        SC.AI.ask(String(initialPrompt).trim());
      }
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
        waitBubble.textContent = uiText("✦ Анализирую документацию и генерирую код…", "✦ Searching docs & generating script…");
        messagesEl.appendChild(waitBubble);
        messagesEl.scrollTop = messagesEl.scrollHeight;

        callExternalLlm(question, cfg).then(function (ans) {
          if (waitBubble.parentNode) waitBubble.parentNode.removeChild(waitBubble);
          appendAnswerBubble(ans);
        }, function (err) {
          if (waitBubble.parentNode) waitBubble.parentNode.removeChild(waitBubble);
          var fallback = generateLocalAnswer(question);
          fallback.text = (SC.lang === "ru"
            ? "⚠ *Внешний API вернул ошибку (" + (err.message || err) + ") — показан ответ встроенного движка:*\n\n"
            : "⚠ *External API error (" + (err.message || err) + ") — showing built-in engine answer:*\n\n") + fallback.text;
          appendAnswerBubble(fallback);
        });
        return;
      }

      appendAnswerBubble(generateLocalAnswer(question));
    }
  };

  // Автоматически добавляем кнопку «✦ AI» в шапку на всех страницах и горячую клавишу Alt+A
  document.addEventListener("DOMContentLoaded", function () {
    ensureIndex();
    var tools = document.querySelector(".top .tools");
    if (tools && !document.getElementById("ai-open-btn")) {
      var btn = document.createElement("button");
      btn.type = "button";
      btn.id = "ai-open-btn";
      btn.className = "btn ai-top-btn";
      btn.innerHTML = '<span class="ai-spark">✦</span><span>AI</span>';
      btn.title = uiText("Умный ИИ-помощник ScriptCraft (Alt+A)", "ScriptCraft Smart AI Assistant (Alt+A)");
      btn.addEventListener("click", function () {
        var qInput = document.getElementById("q") || document.getElementById("ex-q") || document.getElementById("start-q");
        var cur = qInput && qInput.value ? qInput.value.trim() : "";
        SC.AI.open(cur.length >= 3 ? cur : "");
      });
      tools.insertBefore(btn, tools.firstChild);
      document.addEventListener("sc:lang", function () {
        btn.title = uiText("Умный ИИ-помощник ScriptCraft (Alt+A)", "ScriptCraft Smart AI Assistant (Alt+A)");
      });
    }

    document.addEventListener("keydown", function (ev) {
      if (ev.key === "Escape" && modalEl && modalEl.classList.contains("open")) {
        SC.AI.close();
        return;
      }
      if (ev.altKey && (ev.key.toLowerCase() === "a" || ev.key.toLowerCase() === "ф")) {
        ev.preventDefault();
        SC.AI.open();
      }
    });
  });
})();
