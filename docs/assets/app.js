/*
 * ScriptCraft Docs v1.4.7 — общий код для всех страниц:
 * RU/EN строки, тема, скользящий индикатор вкладок (DesignBookmark Motion),
 * живой поиск с быстрым переходом, подсветка синтаксиса .sc/.toml и кнопки копирования.
 */
(function () {
  "use strict";
  var SC = (window.SC = window.SC || {});

  SC.strings = {
    ru: {
      "nav.docs": "Документация",
      "nav.examples": "Примеры",
      "nav.start": "Начало",
      "nav.menu": "Разделы",
      "lang.btn": "EN",
      "lang.title": "Switch to English",
      "theme.title": "Светлая / тёмная тема",
      "github": "GitHub",
      "docs.eyebrow": "Справочник языка · v{v}",
      "docs.title": "Синтаксис ScriptCraft",
      "docs.sub": "Найдите нужную конструкцию, сравните варианты и скопируйте готовый пример.",
      "search.ph": "Умный поиск или вопрос (3d экран, raycast, машина, scale, {_var}…)",
      "search.ask_ai": "✦ Спросить ИИ-помощника: «{q}» →",
      "search.ex_matches": "Готовые шоукейсы по запросу:",
      "chips.all": "Сбросить",
      "chips.new": "Новое в {v}",
      "chips.history": "История версий",
      "card.new": "Новое · v{v}",
      "status.all": "Всего записей: {n}",
      "status.found": "Найдено: {n} из {total}",
      "empty": "Ничего не найдено. Попробуйте другой запрос или сбросьте фильтры.",
      "card.syntax": "Синтаксис",
      "card.example": "Пример",
      "card.related": "См. также",
      "card.since": "v{v}",
      "preview.eyebrow": "Инспектор Студии",
      "preview.title": "Быстрый пример кода",
      "preview.empty": "Выберите любую конструкцию слева или в списке, чтобы увидеть готовый .sc фрагмент.",
      "preview.copy_btn": "⧉ Копировать пример",
      "preview.copied_btn": "✓ Скопировано в буфер!",
      "preview.output": "Вставьте в Studio (F3 + `) и нажмите Ctrl+S",
      "side.examples": "Шоукейсы",
      "side.all_examples": "Все примеры скриптов →",
      "side.sections": "Категории",
      "side.expand": "Все +",
      "side.collapse": "Все −",
      "copy": "Копировать",
      "copied": "✓ Скопировано",
      "copy.fail": "Ошибка",
      "ex.eyebrow": "Готовые проекты · v{v}",
      "ex.title": "Примеры скриптов",
      "ex.sub": "Полноценные мини-игры, Tab-дополнение, тактический HUD, 3D-модели и меню — скопируйте в Studio и выполните /sc reload.",
      "ex.notes": "Обратите внимание",
      "ex.related": "Используемый синтаксис:",
      "foot": "ScriptCraft — скриптовый движок и внутриигровая Studio для Minecraft Forge 1.20.1 · v{v}"
    },
    en: {
      "nav.docs": "Docs",
      "nav.examples": "Examples",
      "nav.start": "Getting started",
      "nav.menu": "Sections",
      "lang.btn": "RU",
      "lang.title": "Переключить на русский",
      "theme.title": "Light / dark theme",
      "github": "GitHub",
      "docs.eyebrow": "Language reference · v{v}",
      "docs.title": "ScriptCraft syntax",
      "docs.sub": "Find any construct, compare syntax variants, and copy a ready-to-run snippet.",
      "search.ph": "Smart search or ask (world screen, raycast, vehicle, scale, {_var}…)",
      "search.ask_ai": "✦ Ask AI Assistant: “{q}” →",
      "search.ex_matches": "Matching showcase scripts:",
      "chips.all": "Reset",
      "chips.new": "New in {v}",
      "chips.history": "Version history",
      "card.new": "New · v{v}",
      "status.all": "Total entries: {n}",
      "status.found": "Found: {n} of {total}",
      "empty": "Nothing found. Try another keyword or reset active filters.",
      "card.syntax": "Syntax",
      "card.example": "Example",
      "card.related": "See also",
      "card.since": "v{v}",
      "preview.eyebrow": "Studio Inspector",
      "preview.title": "Quick code preview",
      "preview.empty": "Pick any construct on the left or center to inspect its ready-to-use .sc snippet.",
      "preview.copy_btn": "⧉ Copy example",
      "preview.copied_btn": "✓ Copied to clipboard!",
      "preview.output": "Paste in Studio (F3 + `) and press Ctrl+S",
      "side.examples": "Showcases",
      "side.all_examples": "Browse all examples →",
      "side.sections": "Categories",
      "side.expand": "Expand",
      "side.collapse": "Collapse",
      "copy": "Copy",
      "copied": "✓ Copied",
      "copy.fail": "Failed",
      "ex.eyebrow": "Ready-to-run showcases · v{v}",
      "ex.title": "Script examples",
      "ex.sub": "Complete minigames, Tab Complete, Tactical HUD, 3D entities, and menus — paste into Studio and run /sc reload.",
      "ex.notes": "Good to know",
      "ex.related": "Used syntax:",
      "foot": "ScriptCraft — scripting engine & in-game Studio for Minecraft Forge 1.20.1 · v{v}"
    }
  };

  function store(key, value) {
    try {
      if (value === undefined) return localStorage.getItem(key);
      localStorage.setItem(key, value);
    } catch (e) { /* file:// fallback */ }
    return null;
  }

  SC.lang = store("sc-lang") === "en" ? "en" : (store("sc-lang") === "ru" ? "ru" : "ru");
  SC.ver = function () {
    return (window.SC_DOCS && window.SC_DOCS.syntax && window.SC_DOCS.syntax.version) || "1.4.7";
  };

  SC.localizeSyntax = function (str) {
    if (window.SC_DOCS && typeof window.SC_DOCS.localizeSyntax === "function") {
      return window.SC_DOCS.localizeSyntax(str, SC.lang);
    }
    return String(str || "");
  };

  SC.localizeCode = function (code) {
    if (window.SC_DOCS && typeof window.SC_DOCS.localizeCode === "function") {
      return window.SC_DOCS.localizeCode(code, SC.lang);
    }
    return SC.tr(code);
  };

  SC.t = function (key, vars) {
    var s = (SC.strings[SC.lang] && SC.strings[SC.lang][key]) || SC.strings.en[key] || key;
    var merged = Object.assign({ v: SC.ver() }, vars || {});
    for (var k in merged) s = s.split("{" + k + "}").join(merged[k]);
    return s;
  };

  SC.tr = function (obj) {
    if (typeof obj === "string") return obj;
    return obj ? (obj[SC.lang] || obj.ru || obj.en || "") : "";
  };

  var root = document.documentElement;
  var savedTheme = store("sc-theme");
  root.setAttribute("data-theme", savedTheme || "dark");
  root.setAttribute("data-lang", SC.lang);
  root.lang = SC.lang;

  SC.updateNavGlide = function () {
    document.querySelectorAll(".nav").forEach(function (nav) {
      var glide = nav.querySelector(".nav-glide");
      if (!glide) {
        glide = document.createElement("span");
        glide.className = "nav-glide";
        nav.insertBefore(glide, nav.firstChild);
      }
      var target = nav._hoverLink || nav.querySelector("a.active");
      if (!target || target.offsetWidth === 0) {
        glide.style.opacity = "0";
        return;
      }
      glide.style.opacity = "1";
      glide.style.width = target.offsetWidth + "px";
      glide.style.transform = "translateX(" + (target.offsetLeft - 4) + "px)";
    });
  };

  SC.applyStrings = function () {
    document.querySelectorAll("[data-i18n]").forEach(function (el) {
      el.textContent = SC.t(el.getAttribute("data-i18n"));
    });
    document.querySelectorAll("[data-i18n-ph]").forEach(function (el) {
      el.placeholder = SC.t(el.getAttribute("data-i18n-ph"));
    });
    document.querySelectorAll("[data-i18n-title]").forEach(function (el) {
      el.title = SC.t(el.getAttribute("data-i18n-title"));
    });
    document.querySelectorAll("button.copy").forEach(function (el) {
      if (!el.classList.contains("ok")) el.textContent = SC.t("copy");
    });
    document.querySelectorAll("[data-i18n-foot]").forEach(function (el) {
      el.textContent = SC.t("foot");
    });
    requestAnimationFrame(SC.updateNavGlide);
  };

  SC.setLang = function (lang) {
    SC.lang = lang;
    store("sc-lang", lang);
    root.setAttribute("data-lang", lang);
    root.lang = lang;
    SC.applyStrings();
    document.dispatchEvent(new CustomEvent("sc:lang"));
  };

  SC.esc = function (s) {
    return String(s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
  };
  SC.inline = function (text) {
    return SC.esc(text)
      .replace(/`([^`]+)`/g, "<code>$1</code>")
      .replace(/\*\*([^*]+)\*\*/g, "<b>$1</b>");
  };
  SC.paras = function (text) {
    return String(text).split(/\n\s*\n/).map(function (p) {
      return "<p>" + SC.inline(p.trim()) + "</p>";
    }).join("");
  };

  SC.readable = function (text) {
    var raw = String(text).trim();
    if (raw.indexOf("\n") >= 0) {
      var lines = raw.split(/\r?\n/).map(function (l) { return l.trim(); }).filter(Boolean);
      return '<ul class="desc-lines">' + lines.map(function (line) {
        var clean = line.replace(/^[•\-]\s+/, "");
        var isSub = /^—\s+/.test(clean);
        return '<li' + (isSub ? ' style="margin-left:14px;opacity:.92"' : "") + ">" + SC.inline(clean) + "</li>";
      }).join("") + "</ul>";
    }
    var parts = raw.split(/(?<=[.!?])\s+(?=(?:`|\*\*|[A-ZА-ЯЁ0-9]))/);
    if (parts.length < 2) return SC.paras(raw);
    return '<ul class="desc-lines">' + parts.map(function (part) {
      return "<li>" + SC.inline(part) + "</li>";
    }).join("") + "</ul>";
  };

  // Syntax Highlighter (.sc / .toml / .json)
  var KW = "on|command|permission|aliases|executable|by|auto|tab|complete|completions|position|parsed|as|offline|function|return|if|else|while|loop|every|wait|stop|cancel|event|define|block|item|entity|namespace|modid|open|screen|dim|no|create|hud|animate|group|waypoint|vignette|crosshair|hitmarker|cutscene|to|from|of|in|radius|is|not|set|for|seconds|ticks|at|size|texture|anchor|color|gradient|border|radius|shadow|blur|layer|smooth|trail|marquee|design|nanovg|font|font_size|hover_anim|enter_anim|idle_anim|list_anim|run|close|keep|all|other|players";
  var FN = "send|broadcast|reply|title|subtitle|action|bar|box|list|row|play|sound|spawn|particle|ring|give|teleport|tp|heal|damage|feed|kill|ignite|extinguish|clear|inventory|gamemode|flying|effect|remove|add|delete|xp|levels|level|experience|execute|console|make|text|button|slot|image|health|max_health|food|hunger|fire|shake|flash|fade|equip|npc";
  var TG = "player|attacker|victim|shooter|targeted|loop-player";
  var SK_RE = new RegExp(
    '("(?:[^"\\\\]|\\\\.)*")' +
    "|(\\{[^}\\s]*\\})" +
    "|(%[^%\\s]+%)" +
    "|(~~?vector\\([^)]*\\))" +
    "|(@[aprse](?:\\[[^\\]]*\\])?)" +
    "|(#[0-9A-Fa-f]{6,8}\\b)" +
    "|(-?\\b\\d+(?:\\.\\d+)?(?:x\\d+)?\\b)" +
    "|(\\b(?:" + TG + ")(?:'s)?(?![\\w-]))" +
    "|(\\b(?:" + KW + ")\\b)" +
    "|(\\b(?:" + FN + ")\\b)" +
    "|(/[a-z0-9_-]+)",
    "g"
  );
  var CLS = [null, "str", "var", "ph", "ph", "tg", "col", "num", "tg", "kw", "fn", "fn"];

  function span(cls, html) { return '<span class="hl-' + cls + '">' + html + "</span>"; }

  function hlString(s) {
    return SC.esc(s).replace(/(\{[^}\s]*\})|(%%?[^%\s]+%%?)|(&amp;[0-9a-fk-or])/g, function (m, v, p) {
      return v ? span("var", m) : p ? span("ph", m) : span("col", m);
    });
  }

  function hlSkLine(line) {
    if (/^\s*#/.test(line)) return span("com", SC.esc(line));
    var out = "", last = 0, m;
    SK_RE.lastIndex = 0;
    while ((m = SK_RE.exec(line))) {
      out += SC.esc(line.slice(last, m.index));
      var g = 1;
      while (g < CLS.length && m[g] === undefined) g++;
      out += g === 1 ? span("str", hlString(m[0])) : span(CLS[g], SC.esc(m[0]));
      last = SK_RE.lastIndex;
    }
    return out + SC.esc(line.slice(last));
  }

  function hlData(line) {
    if (/^\s*#/.test(line)) return span("com", SC.esc(line));
    var commentIdx = -1;
    var inQ = false;
    for (var i = 0; i < line.length; i++) {
      if (line[i] === '"' && line[i - 1] !== "\\") inQ = !inQ;
      else if (line[i] === "#" && !inQ) { commentIdx = i; break; }
    }
    var body = commentIdx >= 0 ? line.slice(0, commentIdx) : line;
    var tail = commentIdx >= 0 ? span("com", SC.esc(line.slice(commentIdx))) : "";
    var re = /("(?:[^"\\]|\\.)*")(\s*:)?|(\[[^\]"]*\])|(\b-?\d+(?:\.\d+)?\b)|(\btrue\b|\bfalse\b)|^(\s*[A-Za-z_][\w.]*)(?=\s*=)/g;
    var out = "", last = 0, m;
    while ((m = re.exec(body))) {
      out += SC.esc(body.slice(last, m.index));
      if (m[1]) out += span(m[2] ? "key" : "str", SC.esc(m[1])) + (m[2] ? SC.esc(m[2]) : "");
      else if (m[3]) out += span("kw", SC.esc(m[3]));
      else if (m[4]) out += span("num", SC.esc(m[4]));
      else if (m[5]) out += span("kw", SC.esc(m[5]));
      else if (m[6]) out += span("key", SC.esc(m[6]));
      last = re.lastIndex;
      if (m[0] === "") re.lastIndex++;
    }
    return out + SC.esc(body.slice(last)) + tail;
  }

  SC.highlight = function (code, lang) {
    var lines = String(code).split("\n");
    if (lang === "text") {
      return lines.map(function (l) {
        return /^\s*#/.test(l) ? span("com", SC.esc(l)) : SC.esc(l).replace(/(\([^)]*\))$/, function (x) { return span("com", x); });
      }).join("\n");
    }
    var fn = lang === "json" || lang === "toml" ? hlData : hlSkLine;
    return lines.map(fn).join("\n");
  };

  SC.codeBlock = function (code, lang, title) {
    var clean = String(SC.localizeCode(code) || "").replace(/\r\n/g, "\n");
    var lineCount = clean.split("\n").length;
    var nums = [];
    for (var i = 1; i <= lineCount; i++) nums.push("<span>" + i + "</span>");
    return '<div class="code"><div class="code-h">' +
      '<span class="code-h-left"><span class="code-dots"><i></i><i></i><i></i></span><span>' + SC.esc(title || lang || "script.sc") + "</span></span>" +
      '<button class="btn copy" type="button" data-code="' + SC.esc(clean) + '">' + SC.esc(SC.t("copy")) + "</button></div>" +
      '<div class="code-body"><div class="code-gutter" aria-hidden="true">' + nums.join("") + "</div>" +
      "<pre><code>" + SC.highlight(clean, lang || "sc") + "</code></pre></div></div>";
  };

  function fallbackCopy(text) {
    var ta = document.createElement("textarea");
    ta.value = text;
    ta.style.position = "fixed";
    ta.style.opacity = "0";
    document.body.appendChild(ta);
    ta.select();
    var ok = false;
    try { ok = document.execCommand("copy"); } catch (e) { ok = false; }
    document.body.removeChild(ta);
    return ok;
  }

  SC.copy = function (text) {
    if (navigator.clipboard && window.isSecureContext) {
      return navigator.clipboard.writeText(text).then(function () { return true; }, function () { return fallbackCopy(text); });
    }
    return Promise.resolve(fallbackCopy(text));
  };

  document.addEventListener("click", function (ev) {
    var btn = ev.target.closest && ev.target.closest("button.copy");
    if (!btn) return;
    SC.copy(btn.getAttribute("data-code")).then(function (ok) {
      btn.textContent = SC.t(ok ? "copied" : "copy.fail");
      btn.classList.toggle("ok", ok);
      setTimeout(function () {
        btn.textContent = SC.t("copy");
        btn.classList.remove("ok");
      }, 1500);
    });
  });

  SC.measure = function () {
    var top = document.querySelector(".top");
    if (top) root.style.setProperty("--hh", top.offsetHeight + "px");
    SC.updateNavGlide();
  };

  function setupNavGlide() {
    document.querySelectorAll(".nav").forEach(function (nav) {
      nav.querySelectorAll("a").forEach(function (a) {
        a.addEventListener("mouseenter", function () {
          nav._hoverLink = a;
          SC.updateNavGlide();
        });
      });
      nav.addEventListener("mouseleave", function () {
        nav._hoverLink = null;
        SC.updateNavGlide();
      });
    });
    SC.updateNavGlide();
  }

  function setupSearchClearEnhancement() {
    document.querySelectorAll(".top-search").forEach(function (box) {
      var inp = box.querySelector("input");
      if (!inp) return;
      var clr = box.querySelector(".search-clear");
      if (!clr) {
        clr = document.createElement("button");
        clr.type = "button";
        clr.className = "search-clear";
        clr.setAttribute("aria-label", "Clear");
        clr.textContent = "✕";
        var kbds = box.querySelector(".search-kbds") || box.querySelector("kbd");
        box.insertBefore(clr, kbds || null);
      }
      function sync() {
        box.classList.toggle("has-val", inp.value.trim().length > 0);
      }
      inp.addEventListener("input", sync);
      clr.addEventListener("click", function (ev) {
        ev.preventDefault();
        inp.value = "";
        sync();
        inp.dispatchEvent(new Event("input", { bubbles: true }));
        inp.focus();
      });
      sync();
    });
  }

  document.addEventListener("DOMContentLoaded", function () {
    var langBtn = document.getElementById("lang-toggle");
    if (langBtn) {
      langBtn.addEventListener("click", function () {
        SC.setLang(SC.lang === "ru" ? "en" : "ru");
      });
    }
    var themeBtn = document.getElementById("theme-toggle");
    if (themeBtn) {
      themeBtn.addEventListener("click", function () {
        var next = root.getAttribute("data-theme") === "dark" ? "light" : "dark";
        root.setAttribute("data-theme", next);
        store("sc-theme", next);
      });
    }
    var staticPreBlocks = [];
    document.querySelectorAll("pre[data-lang]").forEach(function (pre) {
      var code = pre.textContent.replace(/^\n/, "").replace(/\s+$/, "");
      var langAttr = pre.getAttribute("data-lang");
      var titleAttr = pre.getAttribute("data-title");
      var wrap = document.createElement("div");
      wrap.innerHTML = SC.codeBlock(code, langAttr, titleAttr);
      var node = wrap.firstChild;
      pre.parentNode.replaceChild(node, pre);
      staticPreBlocks.push({ node: node, code: code, lang: langAttr, title: titleAttr });
    });
    document.addEventListener("sc:lang", function () {
      staticPreBlocks.forEach(function (b) {
        if (!b.node || !b.node.parentNode) return;
        var wrap = document.createElement("div");
        wrap.innerHTML = SC.codeBlock(b.code, b.lang, b.title);
        var nextNode = wrap.firstChild;
        b.node.parentNode.replaceChild(nextNode, b.node);
        b.node = nextNode;
      });
    });
    setupNavGlide();
    setupSearchClearEnhancement();
    SC.applyStrings();
    SC.measure();
    window.addEventListener("resize", SC.measure);
  });
})();
