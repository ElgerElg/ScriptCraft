/* Shared navigation, icons and command palette. Works without a server. */
(() => {
  'use strict';
  const { SC, SC_DOCS:{ syntax: data, examples } } = window;
  const $ = id => document.getElementById(id);
  const esc = SC.esc, tr = SC.tr, t = SC.label = (ru,en) => SC.lang==='ru' ? ru : en;
  const page = document.body.dataset.page;
  const paths = {
    search:'M20.5 20.5 16 16 M18 10.5a7.5 7.5 0 1 0-15 0 7.5 7.5 0 1 0 15 0',
    book:'M12 6c-3-2-6-2-10-2v15q6-1 10 2 4-3 10-2V4q-6 0-10 2v15',
    file:'M5 2h9l5 5v15H5zM14 2v6h5M9 13h6M9 17h4',
    code:'m7 7-5 5 5 5M17 7l5 5-5 5M14 4l-4 16',
    star:'m12 2 3 6.6 7 .9-5.2 4.8 1.5 7.1-6.3-3.6-6.3 3.6 1.5-7.1L2 9.5l7-.9z',
    bookmark:'M5 4a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v18l-7-5-7 5z',
    grid:'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
    download:'M12 3v12m-5-5 5 5 5-5M3 16v5h18v-5',
    copy:'M9 9h12v12H9zM15 5V3H3v12h2',
    check:'m4 12 5 5L20 6',
    'arrow-right':'M4 12h16m-7-7 7 7-7 7','arrow-left':'M20 12H4m7-7-7 7 7 7',
    'chevron-right':'m9 6 6 6-6 6','chevron-down':'m6 9 6 6 6-6',
    x:'M6 6l12 12M6 18 18 6',
    link:'M10 13a5 5 0 0 0 7 0l4-4a5 5 0 0 0-7-7l-2 2M14 11a5 5 0 0 0-7 0l-4 4a5 5 0 0 0 7 7l2-2',
    menu:'M3 6h18M3 12h18M3 18h18',list:'M9 6h12M9 12h12M9 18h12M3 6h1M3 12h1M3 18h1',
    layers:'M12 2 2 7l10 5 10-5zM2 12l10 5 10-5M2 17l10 5 10-5',
    terminal:'m4 5 7 7-7 7m9 0h7', play:'M6 4v16l14-8z',
    heart:'M12 21 3.5 12.5C-2 5 7 0 12 6c5-6 14-1 8.5 6.5Z',
    box:'M12 2 3 7v10l9 5 9-5V7zM3 7l9 5 9-5M12 12v10',
    monitor:'M4 3h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2M12 17v4m-5 0h10',
    zap:'M13 2 3 14h8l-1 8L21 9h-9z',compass:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M16 8l-2 6-6 2 2-6z',
    external:'M14 3h7v7M21 3 10 14M9 5H4v15h15v-5',
    globe:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M2 12h20M12 2q-9 10 0 20 9-10 0-20',
    sun:'M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0M12 2v2m0 16v2M2 12h2m16 0h2M5 5l1 1m12 12 1 1M5 19l1-1M18 6l1-1',
    moon:'M21 14A9.5 9.5 0 0 1 10 3a9.5 9.5 0 1 0 11 11Z',
    home:'M3 10 12 3l9 7v10a1 1 0 0 1-1 1h-5v-8H9v8H4a1 1 0 0 1-1-1z',
    sparkles:'m10 4 2.2 6.8L19 13l-6.8 2.2L10 22l-2.2-6.8L1 13l6.8-2.2zM19 2v6m-3-3h6',
    rocket:'M7 13c2-6 8-11 15-11 0 7-5 13-11 15zM8 10H3l4-4h5M14 16v5l4-4v-5M4 16l-2 6 6-2M17 8a1 1 0 1 1-2 0 1 1 0 1 1 2 0',
    branch:'M5 3v13a4 4 0 0 0 4 4h5M5 12a6 6 0 0 0 6-6h4M18 3a3 3 0 1 1 0 6 3 3 0 1 1 0-6M17 17a3 3 0 1 1 0 6 3 3 0 1 1 0-6',
    braces:'M9 3C3 3 10 12 3 12c7 0 0 9 6 9M15 3c6 0-1 9 6 9-7 0 0 9-6 9',
    target:'M20 12a8 8 0 1 1-16 0 8 8 0 1 1 16 0M12 2v5m0 10v5M2 12h5m10 0h5M12 12h.1',
    sliders:'M3 6h4m4 0h10M3 18h10m4 0h4M9 3v6m6 6v6M3 12h18',
    wand:'m3 18 13-13 3 3L6 21zM12 9l3 3M5 2v6M2 5h6M19 14v6m-3-3h6M21 2v1',
    history:'M3 11a9 9 0 1 1 2 7M3 5v6h6m3-4v6l3 2',
    tag:'M3 3h9l10 10-9 9L3 12zM8 8h.5',
    enter:'M20 5v9H4m6-6-6 6 6 6'
  };
  paths.package = paths.box;
  const icon = SC.icon = (name,size=18) => `<svg width="${size}" height="${size}" viewBox="0 0 24 24" aria-hidden="true" stroke="currentColor" fill="none" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="${paths[name] || paths.file}"/></svg>`;
  const navigation = () => [
    ['docs','index','book',t('Справочник','Reference')],
    ['examples','examples','code',t('Примеры','Examples')],
    ['guide','start','rocket',t('Начало работы','Get started')]
  ];
  const navLinks = mobile => navigation().map(([id,href,i,label]) =>
    `<a href="${href}.html" ${id===page?'aria-current="page"':''}>${mobile?icon(i):''}${label}</a>`).join('');
  const github = '<svg width="20" height="20" viewBox="0 0 24 24" aria-hidden="true" fill="currentColor"><path d="M12 .7A11.6 11.6 0 0 0 8.3 23.3c.58.1.79-.25.79-.56v-2.2c-3.24.7-3.92-1.37-3.92-1.37-.53-1.34-1.29-1.7-1.29-1.7-1.05-.72.08-.71.08-.71 1.17.08 1.78 1.19 1.78 1.19 1.03 1.78 2.72 1.27 3.38.97.1-.75.4-1.27.74-1.56-2.58-.29-5.3-1.29-5.3-5.75 0-1.27.45-2.31 1.2-3.12-.12-.3-.52-1.48.12-3.08 0 0 .97-.31 3.2 1.19a11 11 0 0 1 5.82 0c2.22-1.5 3.19-1.19 3.19-1.19.64 1.6.24 2.78.12 3.08.75.81 1.2 1.85 1.2 3.12 0 4.47-2.72 5.45-5.31 5.74.42.36.79 1.07.79 2.16v3.23c0 .31.2.67.8.56A11.6 11.6 0 0 0 12 .7Z"/></svg>';
  $('top').innerHTML=`<button id="nav-toggle" class="icon-btn" aria-controls="side" aria-expanded="false" data-i18n-title="nav.menu">${icon('menu',22)}</button>
    <a class="brand" href="index.html"><img alt="" src="assets/mark.svg"><span>ScriptCraft <em>Docs</em></span></a>
    <nav class="primary-nav"></nav>
    <button class="find" id="find" aria-haspopup="dialog">${icon('search',17)}<span></span><kbd>${/Mac/.test(navigator.platform)?'⌘ K':'Ctrl K'}</kbd></button>
    <div class="top-actions">
      <button class="icon-btn lang" id="lang-toggle" data-i18n-title="lang.title">${icon('globe',17)}<span></span></button>
      <button class="icon-btn" id="theme-toggle" data-i18n-title="theme.title"></button><span class="tools-rule"></span>
      <a href="https://github.com/ElgerElg/ScriptCraft" class="icon-btn" target="_blank" rel="noopener" title="GitHub">${github}</a>
    </div>`;
  const side=$('side'), mobile = document.createElement('nav');
  mobile.className='primary-nav mobile-nav';
  const insertNav=()=>{if (!side.contains(mobile)) side.prepend(mobile)};
  new MutationObserver(insertNav).observe(side,{childList:true});
  function updateHeader(){
    $('top').querySelector('nav').innerHTML=navLinks(false);
    mobile.innerHTML=navLinks(true)+'<a href="https://github.com/ElgerElg/ScriptCraft">'+github+' GitHub</a>';
    $('find').querySelector('span').textContent=$('find').title=t('Поиск по документации','Search documentation');
    $('lang-toggle').lastElementChild.textContent=SC.lang.toUpperCase();
    $('theme-toggle').innerHTML=icon(document.documentElement.dataset.theme==='light'?'moon':'sun',19);
    $('nav-shade').ariaLabel=t('Закрыть меню','Close menu');
  }
  updateHeader();
  insertNav();
  document.addEventListener('sc:lang',updateHeader);
  document.addEventListener('sc:theme',updateHeader);
  const toggle=$('nav-toggle');
  function setNav(open){
    document.documentElement.classList.toggle('nav-open',open);
    toggle.setAttribute('aria-expanded',String(open));
    toggle.innerHTML=icon(open?'x':'menu',22);
    $('center').inert=open;
  }
  SC.closeNav=()=>setNav(false);
  toggle.onclick=()=>setNav(toggle.getAttribute('aria-expanded')!=='true');
  $('nav-shade').onclick=SC.closeNav;
  side.addEventListener('click',e=>{if(e.target.closest('a')) SC.closeNav()});
  matchMedia('(max-width:900px)').addEventListener('change',SC.closeNav);
  SC.savedList=(key)=>{
    try { const items=JSON.parse(localStorage.getItem('sc-'+key));return Array.isArray(items)?items:[] }
    catch { return [] }
  };
  SC.saveList=(key,items)=>{try{localStorage.setItem('sc-'+key,JSON.stringify(items))}catch{}};
  SC.entryURL=id=>'index.html#'+encodeURIComponent(id);
  const dialog=document.createElement('dialog');
  dialog.className='palette';
  dialog.innerHTML=`<div class="palette-head">${icon('search',22)}<input type="search" id="q" maxlength="200" aria-autocomplete="list" aria-controls="matches" autocomplete="off" spellcheck="false"><button id="find-close"><kbd>Esc</kbd></button></div>
    <div class="scopes"></div><div id="matches" role="listbox"></div><footer class="palette-foot"></footer>`;
  document.body.append(dialog);
  const input=$('q'), results=$('matches');
  let active=0,scope='all',timeout;
  dialog.addEventListener('close',()=>{clearTimeout(timeout);timeout=null;});
  const entryIndex=new Map(data.entries.map(e=>[e.id,e]));
  const categories=new Map(data.categories.map(c=>[c.id,c]));
  function drawScope(){
    dialog.querySelector('.scopes').innerHTML=[['all',t('Всё','All')],['entries',t('Статьи','Articles')],['examples',t('Примеры','Examples')]].map(([key,name])=>
      `<button data-scope="${key}" aria-pressed="${key===scope}">${name}</button>`).join('');
  }
  function markChoice(n,scroll=true){
    const opts=results.querySelectorAll('a');
    if(!opts.length){input.removeAttribute('aria-activedescendant');return}
    active=(n+opts.length)%opts.length;
    opts.forEach((opt,i)=>opt.setAttribute('aria-selected',String(i===active)));
    input.setAttribute('aria-activedescendant',opts[active].id);
    if(scroll)opts[active].scrollIntoView({block:'nearest'});
  }
  function showResults(){
    clearTimeout(timeout);timeout=null;
    const query=input.value.trim(), q=query.toLowerCase();
    let count=0,html='';
    function option(href,title,i,meta,detail=''){
      html+=`<a href="${esc(href)}" role="option" id="hit-${count++}">${icon(i)}<div><strong>${query?SC.Search.highlight(title,query):esc(title)}</strong>${detail?'<code>'+SC.Search.highlight(detail,query)+'</code>':''}</div><small>${esc(meta)}</small>${icon('enter',15)}</a>`;
    }
    function group(label){ html+='<h4>'+esc(label)+'</h4>' }
    if(!query){
      const recent=SC.savedList('recent').map(id=>entryIndex.get(id)).filter(Boolean).slice(0,4);
      if(recent.length&&scope!=='examples'){
        group(t('Недавно открытые','Recently viewed'));
        recent.forEach(e=>option(SC.entryURL(e.id),tr(e.name),'history',tr(categories.get(e.category))));
      }
      group(t('Быстрый переход','Quick links'));
      if(scope!=='examples'){
        option('start.html',t('Начало работы','Get started'),'rocket','Studio');
        option('index.html?new='+data.version,t('Что нового','What’s new'),'sparkles','v'+data.version);
        ['event-join','struct-command','hud-dynamic'].map(id=>entryIndex.get(id)).filter(Boolean)
          .forEach(e=>option(SC.entryURL(e.id),tr(e.name),'file',tr(categories.get(e.category))));
      }
      if(scope!=='entries')examples.slice(-3).reverse().forEach(x=>option('examples.html#'+x.id,tr(x.title),'code','.sc'));
    }else{
      const projects=scope==='entries'?[]:SC.Search.searchExamples(query,scope==='all'?4:examples.length);
      const best=projects.find(x=>q.length>=4&&[x.id,x.title.ru,x.title.en].some(v=>v.toLowerCase().startsWith(q)));
      const projectLink=x=>option('examples.html#'+x.id,tr(x.title),'code','.sc');
      if(best){ group(t('Проект','Project'));projectLink(best); }
      if(scope!=='examples'){
        const hits=SC.Search.searchEntries(query);
        if(hits.length)group(t('Синтаксис','Syntax')+' · '+hits.length);
        hits.slice(0,scope==='all'?6:24).forEach(e=>{
          const line=SC.Search.matchedSyntaxLines(e,query,1)[0]||SC.localizeSyntax(e.syntax[0]);
          option(SC.entryURL(e.id),tr(e.name),'file',tr(categories.get(e.category)),line.slice(0,160));
        });
        if(hits.length>(scope==='all'?6:24))option('index.html?q='+encodeURIComponent(query),t('Все результаты','All results'),'search',String(hits.length));
      }
      const rest=projects.filter(x=>x!==best);
      if(rest.length)group(t('Примеры','Examples'));
      rest.forEach(projectLink);
      if(!count) html=`<p class="no-hit">${t('Ничего не найдено. Попробуйте другой запрос.','No matches. Try different keywords.')}</p>`;
    }
    results.innerHTML=html;
    results.scrollTop=0;
    markChoice(0,false);
  }
  SC.openSearch=(query='')=>{
    SC.closeNav();
    scope='all';
    input.value=query;
    input.placeholder=t('Название, команда или фрагмент кода…','Title, command or code snippet…');
    input.ariaLabel=input.placeholder;
    dialog.ariaLabel=t('Поиск','Search');
    dialog.querySelector('footer').innerHTML=`<span><kbd>↑</kbd> <kbd>↓</kbd> ${t('выбор','select')}　<kbd>Enter</kbd> ${t('открыть','open')}</span><button data-assist>${icon('sparkles',16)} ${t('Спросить помощника','Ask assistant')}</button>`;
    drawScope();showResults();
    dialog.showModal();input.focus();input.select();
  };
  $('find').onclick=()=>SC.openSearch();
  $('find-close').onclick=()=>dialog.close();
  input.oninput=()=>{clearTimeout(timeout);timeout=setTimeout(showResults,85)};
  dialog.addEventListener('click',e=>{
    if(e.target===dialog || e.target.closest('a')) dialog.close();
    if(e.target.closest('[data-assist]')){dialog.close();SC.AI.open(input.value.trim())}
    const tab=e.target.closest('[data-scope]');
    if(tab){scope=tab.dataset.scope;drawScope();showResults();input.focus()}
  });
  results.onpointermove=e=>{ const a=e.target.closest('a');if(a&&a.ariaSelected!=='true')markChoice(Number(a.id.slice(4)),false) };
  input.onkeydown=e=>{
    if(e.isComposing||!['ArrowUp','ArrowDown','Enter'].includes(e.key))return;
    e.preventDefault();
    if(timeout)showResults();
    if(e.key==='Enter') results.querySelector('[aria-selected=true]')?.click();
    else markChoice(active+(e.key==='ArrowDown'?1:-1));
  };
  document.addEventListener('keydown',e=>{
    if(e.defaultPrevented || document.querySelector('.ai-modal.open,dialog[open]:not(.palette)'))return;
    if(e.key==='Escape'&&!dialog.open)SC.closeNav();
    if((e.ctrlKey||e.metaKey)&&e.code==='KeyK'||e.key==='/'&&!e.ctrlKey&&!e.metaKey&&!e.target.closest('input,textarea,select,[contenteditable]')){
      e.preventDefault(); if(!dialog.open) SC.openSearch();
    }
  });
})();
