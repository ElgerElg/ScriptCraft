/* ScriptCraft Docs — project gallery and per-file source reader. */
(function () {
  "use strict";

  const SC = window.SC;
  const { esc, tr, icon } = SC;
  const lang = (ru, en) => SC.lang === "en" ? en : ru;
  const docs = new Map(window.SC_DOCS.syntax.entries.map(entry => [entry.id, entry]));
  const projects = window.SC_DOCS.examples.slice().reverse();
  const groups = {
    world: ["Мир и 3D", "World & 3D"],
    ui: ["Интерфейсы", "Interfaces"],
    games: ["Мини-игры", "Minigames"],
    basics: ["Основы", "Basics"]
  };

  // Compact names for navigation only. Project pages use the full titles and original source.
  const catalog = {
    "v145-showcase": ["world", "База и транспорт", "Facility & vehicles", "Анимированные ворота, терминал, транспорт и эффекты региона.", "Animated gates, a terminal, vehicles and region effects."],
    loading_screens: ["ui", "Экраны загрузки", "Loading screens", "Два экрана NanoVG для загрузки и обновления ресурсов.", "Two NanoVG screens for resource downloads and reloads."],
    "vehicles-weapons-worldscreen-126": ["world", "Cyber Rover GT", "Cyber Rover GT", "Управление машиной, стрельба лучом и 3D-экран гаража.", "Drive a car, fire a raycast weapon and use a 3D garage terminal."],
    "skins-wardrobe-124": ["world", "Гардероб скинов", "Skin wardrobe", "Примерка HD-скинов, плащей и светящихся слоёв одежды.", "Try HD skins, capes and glowing outfit layers."],
    "tab-complete-114": ["basics", "Подсказки команд", "Command suggestions", "Автодополнение по Tab, проверка прав и разбор аргументов.", "Tab completion, permission checks and argument parsing."],
    "tactical-hud-110": ["ui", "Тактический HUD", "Tactical HUD", "Метки на экране, прицел и анимация полученного урона.", "Waypoints, a crosshair and animated damage feedback."],
    gecko: ["world", "Модели GeckoLib", "GeckoLib models", "Боссы, турели, оружие и анимации моделей из Blockbench.", "Bosses, turrets, weapons and animated Blockbench models."],
    seabattle: ["games", "Морской бой", "Battleship", "Дуэль на двоих с ручной и автоматической расстановкой кораблей.", "A two-player duel with manual or automatic ship placement."],
    "tower-defense": ["games", "Tower Defense", "Tower Defense", "Совместная оборона на шести картах с улучшениями башен.", "Cooperative defense across six maps with tower upgrades."],
    dino: ["games", "Динозаврик", "Dino runner", "Прыжки, препятствия и смена дня и ночи в игровом окне.", "Jumps, obstacles and a day-night cycle inside a GUI."],
    snake: ["games", "Змейка", "Snake", "Управление с клавиатуры, рост змейки и таблица рекордов.", "Keyboard controls, a growing snake and a leaderboard."],
    bag: ["basics", "Сумка", "Bag", "Свой инвентарь с автоматическим сбором предметов.", "A custom inventory that collects items automatically."],
    "features-02": ["basics", "Чат и таймеры", "Chat & timers", "Первый вход, бросок кубика, паузы и повторение действий.", "A first join, a dice roll, delays and repeated actions."],
    "effect-commands": ["basics", "Эффекты в чате", "Chat effects", "Настройка и запуск строк скрипта через игровой чат.", "Configure and run script lines in the game chat."],
    hud: ["ui", "Игровой HUD", "Game HUD", "Полосы, свой хотбар и управление стандартным интерфейсом.", "Status bars, a custom hotbar and vanilla UI controls."],
    armor: ["basics", "Дополнительная броня", "Extra armor", "Вторая полоса здоровья, которая поглощает урон первой.", "A second health bar that absorbs incoming damage first."],
    menu: ["ui", "Лавка", "Shop", "Покупка за монеты через экран со слотами и кнопками.", "Spend coins using a menu with slots and buttons."]
  };

  // Small pixel glyphs use integer coordinates and three tones per project.
  const art = {
    "v145-showcase": ["#41dfac", "M2 14V7h3V3h6v4h3v7H9v-4H7v4Z", "M5 3h6v2H5zM2 7h3v2H2zM11 7h3v2h-3z", "M7 1h2v2H7zM6 6h4v2H6zM3 11h1v2H3zM12 11h1v2h-1z"],
    loading_screens: ["#ab91fa", "M2 1h12v2H2zM2 13h12v2H2zM3 3h2v3h2v2H5V7H3zM11 3h2v4h-2v1H9V6h2zM5 8h2v2H5v3H3V9h2zM9 8h2v1h2v4h-2v-3H9z", "M5 4h6v2H9v2H7V6H5zM5 12h2v-1h2v1h2v1H5z", "M7 9h2v1H7zM2 1h12v1H2z"],
    "vehicles-weapons-worldscreen-126": ["#46bcff", "M1 7h2V5h1V3h8v2h1v2h2v5h-1v2h-3v-2H5v2H2v-2H1z", "M1 7h14v4H1zM4 4h8v1H4z", "M5 5h6v2H5zM2 8h3v2H2zM11 8h3v2h-3z"],
    "skins-wardrobe-124": ["#fa91bc", "M1 4h2V3h3v2h4V3h3v1h2v5h-3v5H4V9H1z", "M2 4h3v2h6V4h3v3h-3v6H5V7H2z", "M4 3h2v2H4zM6 5h4v1H6zM10 3h2v2h-2zM8 7h2v2H8z"],
    "tab-complete-114": ["#ffc064", "M1 2h14v12H1z", "M1 2h14v2H1zM9 10h4v1H9z", "M3 6h2v1h2v3H5v1H3V9h2V8H3zM2 3h2v1H2z"],
    "tactical-hud-110": ["#ff887e", "M3 3h10v2H3zM3 11h10v2H3zM2 5h2v6H2zM12 5h2v6h-2z", "M7 0h2v6H7zM7 10h2v6H7zM0 7h6v2H0zM10 7h6v2h-6z", "M7 7h2v2H7z"],
    gecko: ["#55de83", "M3 3h2V1h2v2h5v2h2v6h-2v2H5v-2H3zM4 6H1V4h3z", "M4 4h7v2h2v4h-3v2H5V9H4z", "M6 6h2v2H6zM10 6h2v2h-2zM5 10h4v1H5z"],
    seabattle: ["#56cbf2", "M1 9h14v2h-2v2H3v-2H1zM7 1h2v8H7zM1 14h14v1H1z", "M7 1h2v8H7zM1 9h14v1H1zM10 4h2v2h2v2h-4z", "M6 2v6H2V6h2V4h1V2zM3 14h3v1H3zM10 14h2v1h-2z"],
    "tower-defense": ["#ceb0ff", "M2 2h3v2h2V2h2v2h2V2h3v5h-2v6h1v2H3v-2h1V7H2z", "M2 5h12v2H2zM4 8h6v5H4zM3 13h4v2H3z", "M2 2h2v3H2zM7 2h2v3H7zM11 2h2v3h-2zM7 9h2v2H7z"],
    dino: ["#7dd171", "M1 5h2v3h3V6h2V2h6v5h-4v2h2v1h-2v2H9v3H7v-3H5v2H3v-3H1z", "M8 2h6v4H9v3H7v2H4V9h2V7h2z", "M9 3h2v1H9zM5 9h2v1H5z"],
    snake: ["#5ce4b2", "M1 6h4v2H3v3h6V8h-3V4h4V2h5v5h-4v6H1z", "M2 10h1v1h7v1H2zM7 5h5v2H7zM10 2h5v3h-5z", "M12 3h2v1h-2zM4 2h2v2H4z"],
    bag: ["#ffbc6b", "M2 5h2V3h2V1h4v2h2v2h2v9H2z", "M4 3h8v9H4zM3 9h10v4H3z", "M6 4h4v1H6zM4 9h8v1H4zM7 10h2v2H7z"],
    "features-02": ["#72c4fa", "M2 2h12v12H2z", "M2 2h11v10H2z", "M4 4h2v2H4zM9 4h2v2H9zM4 9h2v2H4zM9 9h2v2H9zM7 6h1v2H7z"],
    "effect-commands": ["#b8a2ff", "M1 2h14v10H7v1H5v2H3v-3H1z", "M1 2h14v8H1z", "M3 5h10v1H3zM3 7h6v1H3z"],
    hud: ["#fb8287", "M1 3h14v4H1zM1 9h14v4H1z", "M2 4h10v2H2zM2 10h6v2H2z", "M2 4h7v1H2zM2 10h4v1H2z"],
    armor: ["#68defc", "M1 2h5v3h4V2h5v6h-3v6H4V8H1z", "M1 2h4v3h1v1h4V5h1V2h3v4h-3v6H5V6H1z", "M2 2h3v1H2zM11 2h3v1h-3zM5 7h2v4H5zM7 7h3v1H7z"],
    menu: ["#ffab59", "M1 4h14v10H1z", "M1 4h14v4H1zM2 10h12v3H2z", "M2 4h11v1H2zM7 7h2v4H7z"]
  };

  const groupOf = p => catalog[p.id]?.[0] || "basics";
  const nameOf = p => catalog[p.id] ? lang(...catalog[p.id].slice(1, 3)) : tr(p.title);
  const summaryOf = p => catalog[p.id] ? lang(...catalog[p.id].slice(3)) : tr(p.intro);
  function sprite(project, size) {
    const glyph = art[project.id];
    if (!glyph) return icon("file", size);
    const [color, base, mid, high] = glyph;
    return '<svg class="ex-pixel" aria-hidden="true" shape-rendering="crispEdges" viewBox="0 0 16 16" width="' + size + '" height="' + size +
      '" fill="' + color + '"><path d="' + base + '"/><path fill="#111c34" opacity=".42" d="' + base +
      '"/><path d="' + mid + '"/><path fill="white" opacity=".85" d="' + high + '"/></svg>';
  }

  let side, root, file, active, galleryScroll = 0, query = "", group = "", wrap = false;
  const folded = s => String(s).toLowerCase().replace(/ё/g, "е");
  const fileName = block => tr(block.title).match(/[\w.-]+\.(?:sc|toml|json)\b/i)?.[0] || "chat.txt";
  const plural = new Intl.PluralRules("ru");
  const lineCount = p => p.blocks.reduce((n, b) => n + tr(b.code).split("\n").length, 0);
  function countLabel(n) {
    const forms = { one: "строка", few: "строки", many: "строк" };
    return n.toLocaleString(SC.lang) + " " + lang(forms[plural.select(n)], n === 1 ? "line" : "lines");
  }

  function findProjects() {
    if (!query.trim()) return projects;
    const exact = folded(query.trim());
    const titles = projects.filter(p => folded([p.id, nameOf(p), summaryOf(p), ...p.blocks.map(fileName)].join(" ")).includes(exact));
    const matches = SC.Search.searchExamples(query);
    return Array.from(new Set([...titles, ...matches]));
  }

  function searchField(suffix) {
    const label = lang("Поиск по проектам", "Search projects");
    return `<label class="ex-filter ex-filter-${suffix}">
      ${icon("search", 16)}
      <input type="search" autocomplete="off" spellcheck="false" aria-label="${label}" placeholder="${label}" value="${esc(query)}">
    </label>`;
  }

  function renderSide(list) {
    const all = !active && !group;
    const projectLinks = Object.keys(groups).map(id => {
      const subset = list.filter(p => groupOf(p) === id);
      if (!subset.length) return "";
      return `<h2>${lang(...groups[id])}</h2>` + subset.map(p =>
        `<a class="side-link${active === p ? " active" : ""}" href="#${p.id}" title="${esc(tr(p.title))}"
            ${active === p ? 'aria-current="page"' : ''}>${sprite(p, 17)}<span>${esc(nameOf(p))}</span></a>`
      ).join("");
    }).join("");
    side.querySelector(".ex-menu").innerHTML =
      `<a class="side-link${all ? " active" : ""}" href="#projects" data-all>${icon("grid", 17)}
        ${lang("Все проекты", "All projects")}<span class="ex-count">${projects.length}</span></a>` +
      (projectLinks || `<p class="ex-none">${lang("Проекты не найдены", "No projects found")}</p>`);
  }

  function card(p) {
    const [tint] = art[p.id] || ["var(--accent)"];
    return `<a class="ex-card" href="#${p.id}" style="--tint:${tint}" title="${esc(tr(p.title))}">
      <div class="ex-card-top"><span class="ex-emblem">${sprite(p, 32)}</span>
        <div><span>${lang(...groups[groupOf(p)])}</span><h2>${esc(nameOf(p))}</h2></div></div>
      <p>${esc(summaryOf(p))}</p>
      <div class="ex-stats">${icon("code", 15)} ${countLabel(lineCount(p))}
        ${p.downloads?.length ? `<span>${icon("package", 14)} ZIP</span>` : ""}
        <span class="ex-open">${icon("arrow-right", 17)}</span></div>
    </a>`;
  }

  function filter() {
    const matches = findProjects();
    renderSide(matches);
    if (active) return;
    const list = group ? matches.filter(p => groupOf(p) === group) : matches;
    root.querySelector(".ex-tabs").innerHTML = ["", ...Object.keys(groups)].map(id =>
      `<button type="button" aria-pressed="${group === id}" data-group="${id}">
        ${id ? lang(...groups[id]) : lang("Все", "All")}
        <span>${id ? matches.filter(p => groupOf(p) === id).length : matches.length}</span></button>`
    ).join("");
    root.querySelector(".ex-grid").innerHTML = list.length ? list.map(card).join("") :
      `<div class="ex-empty">${icon("search", 28)}<h2>${lang("Проекты не найдены", "No projects found")}</h2>
        <button type="button" data-all>${lang("Сбросить фильтры", "Clear filters")}</button>
        ${query.trim() && SC.AI ? `<button type="button" data-ask>${esc(SC.t("search.ask_ai", {q: query.trim()}))}</button>` : ""}
      </div>`;
  }

  function gallery() {
    document.title = lang("Примеры скриптов", "Script examples") + " · ScriptCraft Docs v" + SC.ver();
    root.innerHTML = `<div class="ex-gallery">
      <h1>${lang("Примеры скриптов", "Script examples")}</h1>
      <p>${lang("Выберите проект, чтобы посмотреть код, скачать файлы и узнать, как он работает.",
          "Pick a project to explore its code, download files and learn how it works.")}</p>
      ${searchField("mobile")}
      <div class="ex-tabs" role="group" aria-label="${lang("Разделы", "Categories")}"></div>
      <div class="ex-grid"></div>
    </div>`;
    filter();
  }

  function detail(p, index) {
    const notes = tr(p.notes) || [];
    const references = (p.related || []).map(id => docs.get(id)).filter(Boolean);
    const downloads = (p.downloads || []).map(d =>
      `<a class="ex-download" href="${esc(d.href)}" download>${icon("package", 21)}
        <span>${esc(tr(d.label))}${d.desc ? `<small>${esc(tr(d.desc))}</small>` : ""}</span>
        ${icon("download", 17)}</a>`).join("");
    document.title = nameOf(p) + " · ScriptCraft Docs v" + SC.ver();
    root.innerHTML = `<article class="ex-detail" id="${p.id}">
      <div class="ex-crumb">
        <a href="#projects">${icon("arrow-left", 16)} ${lang("К проектам", "Back to projects")}</a>
        <button type="button" data-link>${icon("link", 15)} ${lang("Ссылка", "Copy link")}</button>
      </div>
      <div class="ex-project-name">
        <span class="ex-emblem" style="--tint:${art[p.id]?.[0] || "var(--accent)"}">${sprite(p, 40)}</span>
        <h1>${esc(tr(p.title))}</h1>
      </div>
      <div class="ex-intro">${SC.paras(tr(p.intro))}</div>
      ${downloads}
      ${notes.length ? `<details class="ex-notes">
        <summary>${icon("book", 16)} ${esc(SC.t("ex.notes"))} ${icon("chevron-down", 16)}</summary>
        <ul>${notes.map(n => `<li>${SC.inline(n)}</li>`).join("")}</ul></details>` : ""}
      <div class="ex-source"></div>
      ${references.length ? `<section class="ex-references"><h2>${lang("Связанные статьи", "Related articles")}</h2>
        ${references.map(r => `<a href="index.html#${r.id}">${esc(tr(r.name))} ${icon("external", 13)}</a>`).join("")}
      </section>` : ""}
    </article>`;
    renderSide(findProjects());
    const selected = side.querySelector('[aria-current="page"]');
    if (selected && (selected.offsetTop > side.clientHeight + side.scrollTop - 60 || selected.offsetTop < side.scrollTop + 75)) {
      side.scrollTop = selected.offsetTop - side.clientHeight / 2;
    }
    openFile(index);
  }

  function action(id, glyph, label, text = "", extra = "") {
    return `<button type="button" data-act="${id}" aria-label="${esc(label)}" title="${esc(label)}" ${extra}>
      ${icon(glyph, 16)}${text ? `<span>${esc(text)}</span>` : ""}</button>`;
  }

  function openFile(index) {
    const block = active.blocks[index];
    const code = SC.localizeCode(block.code).replace(/\r\n/g, "\n");
    const lines = code.split("\n");
    const view = root.querySelector(".ex-source");
    const label = lang("Найти в коде", "Find in code");
    const toggle = lang("Перенос строк", "Wrap lines");
    const download = lang("Скачать", "Download");
    file = { index, name: fileName(block), code, lines, lang: block.lang, hits: [], cursor: -1 };
    view.innerHTML = `${active.blocks.length > 1 ? `<div class="ex-files">${active.blocks.map((b, i) =>
      `<button type="button" data-file="${i}" aria-pressed="${i === index}">${icon("file", 15)}${esc(fileName(b))}</button>`
    ).join("")}</div>` : ""}
      <div class="ex-path">${esc(tr(block.title))}</div>
      <div class="ex-toolbar">
        <div class="ex-find">${icon("search", 15)}
          <input type="search" placeholder="${label}" aria-label="${label}" spellcheck="false" autocomplete="off">
          <output aria-live="polite"></output>
          ${action("prev", "chevron-down", lang("Предыдущее совпадение", "Previous match"), "", "disabled")}
          ${action("next", "chevron-down", lang("Следующее совпадение", "Next match"), "", "disabled")}
        </div>
        <button type="button" data-act="wrap" aria-pressed="${wrap}" aria-label="${toggle}" title="${toggle}">
          <svg width="17" height="17" viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 4h16M2 9h13a3 3 0 0 1 0 6h-4m2-2-2 2 2 2M2 15h5"/></svg>
        </button>
        ${action("copy", "copy", SC.t("copy"), SC.t("copy"))}
        ${action("download", "download", download + " " + file.name, download)}
      </div>
      <div class="ex-viewport${wrap ? " ex-wrapped" : ""}" tabindex="0" role="region" aria-label="${esc(file.name)}">
        <div class="ex-lines" style="--digits:${String(lines.length).length}ch"></div>
      </div>`;
    // Only one file at a time, including the 4,000+ line Tower Defense example.
    file.viewport = view.querySelector(".ex-viewport");
    file.rows = view.querySelector(".ex-lines");
    file.rows.innerHTML = SC.highlight(code, block.lang).split("\n").map((line, i) =>
      `<div class="ex-line" data-n="${i + 1}"><span>${line}</span></div>`).join("");
  }

  function showMatch(next) {
    const { hits, cursor, lines, rows, viewport } = file;
    if (cursor !== -1) {
      const [prev] = hits[cursor];
      const row = rows.children[prev];
      row.classList.remove("ex-found");
      row.firstElementChild.innerHTML = SC.highlight(lines[prev], file.lang);
    }
    file.cursor = next;
    root.querySelector(".ex-find output").textContent = next < 0 ? "" : `${next + 1}/${hits.length}`;
    if (next < 0) return;
    const [index, start, end] = hits[next];
    const line = lines[index];
    const row = rows.children[index];
    row.classList.add("ex-found");
    row.firstElementChild.innerHTML = SC.highlight(line.slice(0, start), file.lang) +
      "<mark>" + esc(line.slice(start, end)) + "</mark>" + SC.highlight(line.slice(end), file.lang);
    const hit = row.querySelector("mark");
    const mark = hit.getBoundingClientRect();
    const box = viewport.getBoundingClientRect();
    const height = Math.min(box.height, window.visualViewport?.height || innerHeight);
    viewport.scrollTop += mark.top - box.top - height * .35;
    if (!wrap) viewport.scrollLeft += mark.left - box.left - Math.max(80, box.width * .3);
    const visible = hit.getBoundingClientRect();
    if (visible.bottom > (window.visualViewport?.height || innerHeight) - 15 || visible.top < 70) {
      root.querySelector(".ex-toolbar").scrollIntoView({block: "start", behavior: "instant"});
    }
  }

  function findCode(input) {
    showMatch(-1);
    file.hits = [];
    if (input) {
      const term = input.toLowerCase();
      file.lines.forEach((line, i) => {
        const source = line.toLowerCase();
        for (let pos = source.indexOf(term); pos !== -1; pos = source.indexOf(term, pos + term.length)) {
          file.hits.push([i, pos, pos + term.length]);
        }
      });
      if (file.hits.length) showMatch(0);
      else root.querySelector(".ex-find output").textContent = "0/0";
    }
    root.querySelectorAll(".ex-find button").forEach(b => b.disabled = !file.hits.length);
  }

  function move(delta) {
    const count = file.hits.length;
    if (count) showMatch((file.cursor + delta + count) % count);
  }

  async function copy(button, text) {
    const ok = await SC.copy(text);
    if (!button.isConnected) return;
    const original = button.innerHTML;
    button.disabled = true;
    button.innerHTML = icon(ok ? "check" : "x", 16) + " " + esc(SC.t(ok ? "copied" : "copy.fail"));
    setTimeout(() => {
      button.innerHTML = original;
      button.disabled = false;
    }, 1500);
  }

  function downloadFile() {
    const a = document.createElement("a");
    const url = URL.createObjectURL(new Blob([file.code], { type: "text/plain;charset=utf-8" }));
    a.href = url;
    a.download = file.name;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 30000);
  }

  function route(event) {
    const last = active;
    const [id, filename] = location.hash.slice(1).split("/");
    active = projects.find(p => p.id === id);
    if (active && !findProjects().includes(active)) query = "";
    side.innerHTML = `<div class="ex-side-top">${searchField("side")}</div>
      <nav class="ex-menu" aria-label="${lang("Проекты", "Projects")}"></nav>`;
    file = null;
    if (active) detail(active, Math.max(0, active.blocks.findIndex(b => fileName(b) === filename)));
    else gallery();
    scrollTo({ top: last && !active ? galleryScroll : 0, behavior: "instant" });
    if (event) document.getElementById("center").focus({ preventScroll: true });
  }

  function updateQuery(value) {
    query = value;
    if (active) {
      history.pushState(null, "", "#projects");
      active = file = null;
      gallery();
    } else {
      filter();
    }
    document.querySelectorAll(".ex-filter input").forEach(input => {
      if (input.value !== value) input.value = value;
    });
    scrollTo({ top: 0, behavior: "instant" });
  }

  function click(event) {
    const el = event.target.closest("button,a");
    if (!el || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
    if (el.matches("[data-all]")) {
      event.preventDefault();
      group = "";
      updateQuery("");
      SC.closeNav();
    } else if (el.matches('a[href^="#"]')) {
      if (!active) galleryScroll = scrollY;
      SC.closeNav();
      if (el.hash === location.hash) scrollTo({ top: 0, behavior: "instant" });
    } else if (el.matches("[data-group]")) {
      group = el.dataset.group;
      filter();
      root.querySelector('[aria-pressed="true"]').focus({ preventScroll: true });
    } else if (el.matches("[data-link]")) {
      copy(el, location.href);
    } else if (el.matches("[data-file]")) {
      openFile(Number(el.dataset.file));
      history.replaceState(null, "", "#" + active.id + (file.index ? "/" + file.name : ""));
      root.querySelector(".ex-files [aria-pressed=true]").focus({ preventScroll: true });
    } else if (el.matches("[data-ask]")) {
      SC.AI.open(query.trim());
    } else if (el.dataset.act) {
      switch (el.dataset.act) {
        case "copy": copy(el, file.code); break;
        case "download": downloadFile(); break;
        case "prev": move(-1); break;
        case "next": move(1); break;
        case "wrap":
          wrap = !wrap;
          el.setAttribute("aria-pressed", String(wrap));
          file.viewport.classList.toggle("ex-wrapped", wrap);
          if (file.cursor >= 0) showMatch(file.cursor);
          break;
      }
    }
  }

  document.addEventListener("DOMContentLoaded", () => {
    side = document.getElementById("side");
    root = document.getElementById("examples");
    document.querySelector(".skip-link")?.addEventListener("click", event => {
      event.preventDefault();
      document.getElementById("center").focus();
    });
    [root, side].forEach(container => {
      container.addEventListener("click", click);
      container.addEventListener("input", e => {
        if (e.target.matches(".ex-filter input")) updateQuery(e.target.value);
        if (e.target.matches(".ex-find input")) findCode(e.target.value);
      });
      container.addEventListener("keydown", e => {
        if (e.target.matches(".ex-find input") && e.key === "Enter") {
          e.preventDefault();
          move(e.shiftKey ? -1 : 1);
        }
      });
    });
    addEventListener("hashchange", route);
    document.addEventListener("sc:lang", () => {
      const scroll = file?.viewport.scrollTop, y = scrollY;
      route();
      if (file) file.viewport.scrollTop = scroll || 0;
      scrollTo({top: y, behavior: "instant"});
    });
    route();
  });
})();
