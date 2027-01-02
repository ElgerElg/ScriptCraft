// Getting started. Shared header, language, clipboard and syntax highlighting live in app.js.
(() => {
  'use strict';
  const SC = window.SC;
  const text = (ru, en) => SC.lang === 'en' ? en : ru;
  const byId = id => document.getElementById(id);
  const all = selector => Array.from(document.querySelectorAll(selector));
  const label = (el, name) => {
    el.title = name;
    el.setAttribute('aria-label', name);
  };
  all('[data-guide-icon]').forEach(icon => {
    icon.setAttribute('aria-hidden', 'true');
    icon.innerHTML = SC.icon(icon.dataset.guideIcon, 16);
  });

  // Link state follows the heading that has passed the top of the reading area.
  const links = all('#guide-nav a');
  const sections = links.map(link => byId(link.hash.slice(1)));
  const meter = document.querySelector('.guide-meter div');
  const counter = byId('guide-counter');
  const number = n => String(n).padStart(2, '0');
  let current = -1;
  let scheduled = false;
  function updatePosition() {
    scheduled = false;
    const doc = document.documentElement;
    const limit = Math.max(1, doc.scrollHeight - doc.clientHeight);
    const offset = parseFloat(getComputedStyle(doc).scrollPaddingTop) || 0;
    let active = 0;
    sections.forEach((section, i) => {
      if (section.getBoundingClientRect().top <= offset + 4) active = i;
    });
    const fraction = Math.min(1, Math.max(0, scrollY / limit));
    meter.style.transform = 'scaleX(' + fraction + ')';
    byId('guide').style.setProperty('--read', fraction);
    if (scrollY >= limit - 2) active = sections.length - 1;
    if (current === active) return;
    current = active;
    counter.textContent = number(active + 1) + ' / ' + number(links.length);
    links.forEach((link, i) => {
      link.classList.toggle('active', i === active);
      if (i === active) link.setAttribute('aria-current', 'location');
      else link.removeAttribute('aria-current');
    });
  }
  function queueUpdate() {
    if (!scheduled) requestAnimationFrame(updatePosition);
    scheduled = true;
  }
  window.addEventListener('scroll', queueUpdate, { passive: true });
  window.addEventListener('resize', queueUpdate);
  if (window.ResizeObserver) new ResizeObserver(queueUpdate).observe(byId('guide'));

  // Studio tabs and screenshot viewer share one selection.
  const tabs = all('#studio-tabs button');
  const panels = tabs.map(tab => byId(tab.getAttribute('aria-controls')));
  const viewer = byId('guide-zoom');
  const largeImage = byId('zoom-image');
  let selected = 0;
  function showImage() {
    const image = panels[selected].querySelector('img');
    largeImage.src = image.src;
    largeImage.alt = image.alt;
    const caption = tabs[selected].querySelector('.l-' + SC.lang).textContent;
    byId('zoom-label').textContent = (selected + 1) + ' / ' + tabs.length + ' · ' + caption;
  }
  function selectTab(index) {
    selected = (index + tabs.length) % tabs.length;
    tabs.forEach((tab, i) => {
      tab.setAttribute('aria-selected', String(i === selected));
      tab.tabIndex = i === selected ? 0 : -1;
      tab.classList.toggle('active', i === selected);
      panels[i].hidden = i !== selected;
      panels[i].classList.toggle('active', i === selected);
    });
    if (viewer.open) showImage();
  }
  tabs.forEach((tab, i) => {
    tab.addEventListener('click', () => selectTab(i));
    panels[i].querySelector('[data-zoom]').addEventListener('click', () => {
      showImage();
      viewer.showModal();
    });
  });
  function moveTab(event) {
    const destinations = { ArrowLeft: selected - 1, ArrowRight: selected + 1, Home: 0, End: tabs.length - 1 };
    if (typeof destinations[event.key] !== 'number') return;
    event.preventDefault();
    selectTab(destinations[event.key]);
    if (!viewer.open) tabs[selected].focus();
  }
  byId('studio-tabs').addEventListener('keydown', moveTab);
  viewer.addEventListener('keydown', moveTab);
  viewer.addEventListener('click', event => {
    const action = event.target.closest('button')?.dataset.zoomAction;
    if (action === 'next') selectTab(selected + 1);
    else if (action === 'previous') selectTab(selected - 1);
    else if (action === 'close' || event.target === viewer || event.target === largeImage) viewer.close();
  });
  viewer.addEventListener('close', () => panels[selected].querySelector('[data-zoom]').focus({ preventScroll: true }));

  const commands = all('#guide-commands .cmd-card');
  const filter = byId('command-filter');
  function filterCommands() {
    const query = filter.value.toLowerCase().trim().split(/\s+/);
    let visible = 0;
    commands.forEach(row => {
      const words = row.textContent.toLowerCase();
      row.hidden = query.some(term => !words.includes(term));
      if (!row.hidden) visible++;
    });
    byId('cmd-empty').hidden = visible > 0;
    byId('cmd-count').textContent = visible + ' / ' + commands.length;
  }
  filter.addEventListener('input', filterCommands);
  // Keep both the source build commands and the chat examples ready to paste.
  all('.callout-banner code').forEach(sample => {
    if (!/^(?:\.\\gradlew|\.\/gradlew|\?.)/.test(sample.textContent)) return;
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'sample-copy';
    button.dataset.copyCmd = button.textContent = sample.textContent;
    button.insertAdjacentHTML('beforeend', SC.icon('copy', 12));
    sample.replaceWith(button);
  });
  const copyButtons = all('[data-copy-cmd]');
  copyButtons.forEach(button => {
    let timeout;
    const size = button.classList.contains('sample-copy') ? 12 : 16;
    const setIcon = name => {
      button.querySelector('svg').outerHTML = SC.icon(name, size);
    };
    button.addEventListener('click', async () => {
      const ok = await SC.copy(button.dataset.copyCmd);
      button.classList.toggle('ok', ok);
      setIcon(ok ? 'check' : 'x');
      label(button, SC.t(ok ? 'copied' : 'copy.fail'));
      clearTimeout(timeout);
      timeout = setTimeout(() => {
        button.classList.remove('ok');
        setIcon('copy');
        label(button, SC.t('copy') + ' ' + button.dataset.copyCmd);
      }, 1400);
    });
  });

  const groups = all('.guide .cfg-box');
  const toggle = byId('toggle-config');
  function updateToggle() {
    toggle.textContent = groups.every(group => group.open)
      ? text('Свернуть все', 'Collapse all')
      : text('Развернуть все', 'Expand all');
  }
  groups.forEach(group => group.addEventListener('toggle', updateToggle));
  toggle.addEventListener('click', () => {
    const open = groups.some(group => !group.open);
    groups.forEach(group => { group.open = open; });
  });
  function localize() {
    filter.placeholder = text('Поиск по командам и описаниям', 'Filter commands and descriptions');
    filter.setAttribute('aria-label', filter.placeholder);
    copyButtons.forEach(btn => label(btn, SC.t('copy') + ' ' + btn.dataset.copyCmd));
    label(viewer.querySelector('[data-zoom-action="previous"]'), text('Предыдущий снимок', 'Previous screenshot'));
    label(viewer.querySelector('[data-zoom-action="next"]'), text('Следующий снимок', 'Next screenshot'));
    label(viewer.querySelector('[data-zoom-action="close"]'), text('Закрыть', 'Close'));
    if (viewer.open) showImage();
    updateToggle();
    queueUpdate();
  }
  document.addEventListener('sc:lang', localize);
  localize();
  filterCommands();
})();
