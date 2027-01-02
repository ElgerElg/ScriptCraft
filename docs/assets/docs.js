/* Reference, version history and personal reading list. Data stays in data/syntax.js. */
(() => {
  'use strict';
  const { SC, SC_DOCS:{ syntax:{ entries, categories, releases, version }, examples } } = window;
  const {label:t, icon, esc, tr} = SC;
  const byId = new Map(entries.map(e=>[e.id,e]));
  const byCat = new Map(categories.map(c=>[c.id,c]));
  const groups = new Map(categories.map(c=>[c.id,entries.filter(e=>e.category===c.id)]));
  const container = document.getElementById('docs'), side=document.getElementById('side');
  const saved=new Set(SC.savedList('bookmarks').filter(id=>byId.has(id)));
  const recent=SC.savedList('recent').filter(id=>byId.has(id));
  let compact=SC.savedList('layout')[0]==='list', expanded='', mode, current, selected, release, search;
  const info={
    events:['zap','mint','Вход, урон, клики и движение','Join, damage, clicks and movement'],
    structures:['layers','blue','Команды, функции и циклы','Commands, functions and loops'],
    effects:['wand','purple','Действия, звуки и анимации','Actions, sounds and animations'],
    conditions:['branch','orange','Сравнения и проверки','Comparisons and checks'],
    expressions:['braces','pink','Значения и плейсхолдеры','Values and placeholders','Выражения','Expressions'],
    targets:['target','cyan','Игроки, сущности и селекторы','Players, entities and selectors','Цели','Targets'],
    screen:['monitor','blue','Кнопки, слоты и меню','Buttons, slots and menus'],
    hud:['grid','purple','Шкалы, текст и оверлеи','Bars, text and overlays'],
    nbt:['box','orange','Данные предметов и блоков','Item and block data','NBT и теги','NBT & tags'],
    commands:['terminal','mint','Управление модом через /sc','Manage the mod with /sc'],
    config:['sliders','cyan','Настройки ScriptCraft','ScriptCraft settings'],
    all:['book','slate','Весь синтаксис в одном списке','The complete syntax list','Все статьи','All articles']
  };
  const title=id=>info[id][4]?t(...info[id].slice(4)):tr(byCat.get(id));
  const catIcon=(id,size)=>icon(info[id][0],size);
  const updated=(e,v=version)=>e.since===v||Object.hasOwn(releases[v],e.id);
  const countLabel=n=>n+' '+t(n%10===1&&n%100!==11?'статья':n%10>=2&&n%10<=4&&(n%100<10||n%100>=20)?'статьи':'статей',n===1?'article':'articles');
  const urlFor=id=>'index.html?cat='+id;
  const readURL=id=>'index.html#'+id;
  const fresh=v=>`<span class="fresh">${t('Новое','New')} ${v}</span>`;
  function sidebar(){
    const y=side.scrollTop;
    const section=(id,href,i,label,end='')=>`<a class="side-link ${mode===id?'active':''}" href="${href}">${icon(i)}${label}${end}</a>`;
    const items=Object.keys(info).filter(id=>id!=='all').map(id=>{
      const selectedCat=current?.category===id||selected.includes(id);
      const open=expanded===id;
      return `<section class="side-cat tone-${info[id][1]}">
        <div class="side-row ${selectedCat?'selected':''}">
          <a class="side-link" href="${urlFor(id)}">${catIcon(id,17)}${esc(title(id))}<small>${groups.get(id).length}</small></a>
          <button class="expand" data-expand="${id}" aria-expanded="${open}" aria-label="${esc(tr(byCat.get(id)))}">${icon('chevron-right',15)}</button>
        </div>
        ${open?' <div class="subtree">'+groups.get(id).map(e=>`<a href="${readURL(e.id)}" ${current===e?'aria-current="page"':''}>${esc(tr(e.name))}</a>`).join('')+'</div>':''}
      </section>`;
    }).join('');
    side.innerHTML=`<div class="side-content">
      <div class="side-main">
        ${section('home','index.html','home',t('Обзор','Overview'))}
        ${section('saved','index.html?saved','bookmark',t('Избранное','Bookmarks'),'<small id="saved-n">'+(saved.size||'')+'</small>')}
        ${section('release','index.html?new='+version,'sparkles',t('Что нового','What’s new'),'<span class="ver-pill">v'+version+'</span>')}
      </div>
      <h2 class="side-caption">${t('Разделы','Categories')}</h2>
      ${items}
      <div class="side-bottom">
        ${section('all',urlFor('all'),'list',t('Все статьи','All articles'),'<small>'+entries.length+'</small>')}
        <button class="side-link" data-ask>${icon('sparkles')}${t('Помощник','Assistant')}</button>
      </div>
    </div>`;
    side.scrollTop=y;
    const cur=side.querySelector('[aria-current]');
    if(cur && (cur.offsetTop<y || cur.offsetTop+40>y+side.clientHeight))side.scrollTop=cur.offsetTop-side.clientHeight*.4;
  }
  function viewSwitch(){
    return `<div class="view-toggle">${['grid','list'].map((i,n)=>`<button data-layout="${i}" title="${n?t('Список','List'):t('Сетка','Grid')}" aria-pressed="${Boolean(n)===compact}">${icon(i,17)}</button>`).join('')}</div>`;
  }
  function overview(){
    return `<section class="hero">
      <div class="hero-art" aria-hidden="true"><img src="assets/coding.png" alt="" width="1942" height="809" fetchpriority="high"></div>
      <div class="hero-copy">
        <div class="platform">${icon('box',16)} Minecraft Forge 1.20.1</div>
        <h1>${t('Справочник синтаксиса','Syntax reference')}</h1>
        <p>${t(countLabel(entries.length)+' и '+examples.length+' готовых примеров для ScriptCraft',countLabel(entries.length)+' and '+examples.length+' ready-to-use ScriptCraft examples')}</p>
        <div class="hero-links"><a class="btn primary" href="start.html">${icon('rocket',17)}${t('Быстрый старт','Quick start')}</a>
          <a class="btn" href="examples.html">${icon('code',17)}${t('Примеры','Examples')}</a></div>
      </div></section>
      <div class="section-title"><h2>${t('Разделы справочника','Browse by category')}</h2>${viewSwitch()}</div>
      <div class="cat-grid ${compact?'rows':''}">
        ${Object.keys(info).map(id=>{
          const [i,tone,ru,en]=info[id],n=groups.get(id)?.length||entries.length;
          return `<a class="cat-card tone-${tone}" href="${urlFor(id)}">
            <span class="cat-art">${icon(i,23)}</span>
            <div class="cat-name"><h3>${esc(title(id))}</h3><span>${countLabel(n)}</span></div>
            <span class="cat-desc">${t(ru,en)}</span>
            ${icon('arrow-right',17)}
          </a>`
        }).join('')}
      </div>
      ${recent.length?`<div class="section-title"><h2>${t('Недавно открытые','Recently viewed')}</h2><button class="subtle" data-clear>${t('Очистить','Clear')}</button></div>${rows(recent.slice(0,4).map(id=>byId.get(id)))}`:''}
      <div class="section-title"><h2>${t('Что нового','What’s new')} <span class="release-num">v${version}</span></h2><a class="subtle" href="index.html?new=${version}">${t('Все изменения','All changes')} ${icon('arrow-right',16)}</a></div>
      ${rows(entries.filter(e=>updated(e)).slice(0,3))}
      <footer class="docs-footer">ScriptCraft Docs · v${version}<a href="https://www.curseforge.com/minecraft/mc-mods/script-craft" target="_blank" rel="noopener">CurseForge ${icon('external',14)}</a></footer>`;
  }
  const bookmark=id=>`<button type="button" class="icon-btn bookmark" data-bookmark="${id}" aria-pressed="${saved.has(id)}" title="${saved.has(id)?t('Убрать из избранного','Remove bookmark'):t('В избранное','Bookmark')}">${icon('bookmark',17)}</button>`;
  function releaseText(note,id){
    const text=tr(note);
    return '<p id="change-'+id+'" class="change'+(text.length>220?' preview':'')+'">'+SC.inline(text)+'</p>';
  }
  function showMore(note,id){
    return note && tr(note).length>220
      ? '<button class="more-note" aria-expanded="false" aria-controls="change-'+id+'">'+t('Показать полностью','Read more')+'</button>'
      : '';
  }
  function rows(list){
    return `<div class="result-list">${list.map(e=>{
      const syntax=(search&&SC.Search.matchedSyntaxLines(e,search,1)[0])||SC.localizeSyntax(e.syntax[0]);
      const note=release && releases[release][e.id];
      const mark=str=>search?SC.Search.highlight(str,search):esc(str);
      return `<div class="result tone-${info[e.category][1]}">
        <a href="${readURL(e.id)}">
          ${catIcon(e.category,19)}
          <div><div class="result-name"><strong>${mark(tr(e.name))}</strong>${updated(e,release||version)?fresh(release||version):''}</div>
          ${note?releaseText(note,e.id):'<code>'+mark(syntax.split('\n')[0])+'</code>'}</div>
        </a>${bookmark(e.id)}${showMore(note,e.id)}
      </div>`;
    }).join('')}</div>`;
  }
  function getEntries(){
    const accept=e=>(!release||updated(e,release)) && (mode!=='saved'||saved.has(e.id));
    return SC.Search.searchEntries(search,{cats:Object.fromEntries(selected.map(id=>[id,true])),includeEntry:accept});
  }
  const crumb=(label,url)=>`<a href="${url}">${esc(label)}</a>${icon('chevron-right',14)}`;
  const home=()=>crumb(t('Обзор','Overview'),'index.html');
  function listing(){
    const head=mode==='saved'?t('Избранное','Bookmarks'):release?t('Что нового в ','What’s new in ')+release:
      search?t('Результаты поиска','Search results'):selected.length===1?tr(byCat.get(selected[0])):title('all');
    const hits=getEntries();
    const state=new URLSearchParams(location.search);
    const filters=categories.map(c=>{
      const id=c.id,on=selected.includes(id);
      const next=new URLSearchParams(state);
      const cats=on?selected.filter(k=>k!==id):[...selected,id];
      next.set('cat',cats.join(',')||'all');
      return `<a class="filter ${on?'on':''}" href="index.html?${esc(next.toString())}">${esc(title(id))}${on?icon('x',14):''}</a>`
    }).join('');
    const reset=new URLSearchParams(state);reset.set('cat','all');
    return `<div class="crumbs">${home()}${esc(head)}</div>
      <div class="list-heading"><h1>${esc(head)} <span class="amount">${hits.length}</span></h1>
      ${release?`<select id="version" aria-label="${t('История версий','Version history')}">${Object.keys(releases).map(v=>`<option ${v===release?'selected':''} value="${v}">${t('Новое в ','New in ')}${v}</option>`).join('')}</select>`:''}</div>
      <div class="list-controls">
        <label>${icon('search',17)}<input id="filter" type="search" value="${esc(search)}" aria-label="${t('Фильтр','Filter')}" placeholder="${t('Найти в списке…','Filter articles…')}"></label>
        <button class="btn" data-filters aria-expanded="false">${icon('sliders',16)}${t('Разделы','Categories')}${selected.length?' · '+selected.length:''}</button>
      </div>
      <div class="filters" hidden><a class="filter ${selected.length?'':'on'}" href="index.html?${esc(reset.toString())}">${t('Все','All')}</a>${filters}</div>
      <div id="hits">${renderHits(hits)}</div>`;
  }
  function renderHits(hits){
    if(hits.length)return rows(hits);
    const empty=mode==='saved'&&!saved.size;
    return `<div class="empty">${icon(empty?'bookmark':'search',32)}<h2>${empty?t('Здесь будут ваши закладки','Your bookmarks will appear here'):t('Ничего не найдено','No matches')}</h2>
      <p>${empty?t('Нажмите на закладку рядом с названием статьи.','Use the bookmark next to an article title.'):t('Попробуйте другие слова или разделы.','Try different keywords or categories.')}</p>
      <a class="btn" href="index.html?cat=all">${t('Все статьи','All articles')}</a></div>`;
  }
  function article(e){
    const cat=byCat.get(e.category), all=groups.get(e.category), i=all.indexOf(e);
    const note=releases[version][e.id], related=e.related.map(id=>byId.get(id)).filter(Boolean);
    const nav=(entry,prev)=>entry?`<a href="${readURL(entry.id)}"><small>${prev?t('Назад','Previous'):t('Далее','Next')} ${icon(prev?'arrow-left':'arrow-right',15)}</small>${esc(tr(entry.name))}</a>`:'<span></span>';
    const headings={syntax:t('Синтаксис','Syntax'),desc:t('Описание','Description'),sample:t('Пример','Example')};
    if(related.length)headings.related=t('Смотрите также','Related articles');
    return `<div class="crumbs">${home()}${crumb(tr(cat),urlFor(cat.id))}${esc(tr(e.name))}</div>
      <div class="reading"><article>
        <div class="meta">${updated(e)?fresh(version):''}<span>${t('С версии','Since')} ${esc(e.since)}</span>
          ${bookmark(e.id)}<button class="icon-btn" data-link title="${t('Скопировать ссылку','Copy link')}">${icon('link',17)}</button></div>
        <h1>${esc(tr(e.name))}</h1>
        ${note?'<div class="note">'+releaseText(note,e.id)+showMore(note,e.id)+'</div>':''}
        <section id="syntax"><h2>${headings.syntax}</h2>
          <div class="signatures">${e.syntax.map(raw=>{
            const code=SC.localizeSyntax(raw);
            return `<div><pre><code>${SC.highlight(code,e.category==='config'?'toml':'sc')}</code></pre><button class="icon-btn" data-signature="${esc(code)}" title="${SC.t('copy')}">${icon('copy',16)}</button></div>`;
          }).join('')}</div>
        </section>
        <section id="desc"><h2>${headings.desc}</h2><div class="article-text">${SC.readable(tr(e.desc))}</div></section>
        <section id="sample"><h2>${headings.sample}</h2>
          ${SC.codeBlock(e.example,e.category==='config'?'toml':'sc',e.category==='config'?'scriptcraft/config.toml':e.id+'.sc')}
        </section>
        ${related.length?`<section id="related"><h2>${headings.related}</h2><div class="related">${related.map(r=>`<a href="${readURL(r.id)}">${catIcon(r.category,16)}${esc(tr(r.name))}</a>`).join('')}</div></section>`:''}
        <nav class="sequence">${nav(all[i-1],true)}${nav(all[i+1],false)}</nav>
      </article>
      <nav class="outline"><h3>${t('На странице','On this page')}</h3>${Object.entries(headings).map(([id,h])=>`<button data-scroll="${id}">${h}</button>`).join('')}</nav></div>`;
  }

  let renderedURL;
  function render(reset=true){
    const params=new URLSearchParams(location.search);
    renderedURL=location.href;
    search=params.get('q')||'';
    const anchor=location.hash.slice(1);
    current=byId.get(anchor);
    selected=(params.get('cat')||'').split(',').filter(id=>byCat.has(id));
    release=Object.hasOwn(releases,params.get('new'))?params.get('new'):'';
    mode=current?'article':release?'release':params.has('saved')?'saved':search?'search':selected.length?'category':params.has('cat')?'all':'home';
    expanded=current?.category||'';
    if(current){
      recent.splice(0,recent.length,current.id,...recent.filter(id=>id!==current.id).slice(0,7));
      SC.saveList('recent',recent);
    }
    sidebar();
    container.innerHTML=mode==='home'?overview():current?article(current):listing();
    document.title=(current?tr(current.name):container.querySelector('h1').firstChild.textContent.trim())+' · ScriptCraft Docs v'+version;
    SC.closeNav();
    if(reset){
      window.scrollTo(0,0);
      container.animate?.([{opacity:.4,transform:'translateY(5px)'},{opacity:1,transform:'none'}],
        {duration:matchMedia('(prefers-reduced-motion:reduce)').matches?0:180});
    }
    updateOutline();
  }
  function visit(url){
    if(location.href!==url)history.pushState(null,'',url);
    render();
  }
  window.SC_JUMP_ENTRY=id=>{if(byId.has(id))visit(new URL(readURL(id),location.href).href)};
  window.addEventListener('popstate',()=>render(false));
  window.addEventListener('hashchange',()=>{if(location.href!==renderedURL)render()});
  document.addEventListener('sc:lang',()=>render(false));
  function updateOutline(){
    if(!current)return;
    const nodes=container.querySelectorAll('[data-scroll]');
    let selected=0;
    nodes.forEach((b,i)=>{if(document.getElementById(b.dataset.scroll).getBoundingClientRect().top<140) selected=i});
    if(window.scrollY+innerHeight>=document.documentElement.scrollHeight-1)selected=nodes.length-1;
    nodes.forEach((b,i)=>b.classList.toggle('on',i===selected));
  }
  window.addEventListener('scroll',updateOutline,{passive:true});
  document.addEventListener('click',async ev=>{
    const b=ev.target.closest('button,a');
    if(!b||ev.defaultPrevented)return;
    if(b.matches('.skip-link')){
      ev.preventDefault();document.getElementById('center').focus();return;
    }
    if(b.matches('a')&&!ev.ctrlKey&&!ev.metaKey&&!ev.shiftKey&&!ev.altKey&&ev.button===0&&!b.target){
      if(b.href.startsWith(new URL('index.html',location.href).href)&&!b.classList.contains('ai-ref-pill')){
        ev.preventDefault(); visit(b.href);
        document.getElementById('center').focus({preventScroll:true});
      }
      return;
    }
    const d=b.dataset;
    if(b.classList.contains('more-note')){
      const preview=document.getElementById(b.getAttribute('aria-controls')).classList.toggle('preview');
      b.setAttribute('aria-expanded',String(!preview));
      b.textContent=preview?t('Показать полностью','Read more'):t('Свернуть','Show less');
    }else if(d.expand){
      expanded=expanded===d.expand?'':d.expand;
      sidebar();
      side.querySelector('[data-expand="'+d.expand+'"]').focus({preventScroll:true});
    }else if(d.bookmark){
      if(saved.has(d.bookmark))saved.delete(d.bookmark);else saved.add(d.bookmark);
      SC.saveList('bookmarks',[...saved]);
      if(mode==='saved')render(false);
      else{
        document.getElementById('saved-n').textContent=saved.size||'';
        container.querySelectorAll('[data-bookmark="'+d.bookmark+'"]').forEach(el=>{el.outerHTML=bookmark(d.bookmark)});
      }
    }else if(d.layout){
      compact=d.layout==='list'; SC.saveList('layout',[d.layout]);
      container.querySelector('.cat-grid').classList.toggle('rows',compact);
      container.querySelector('.view-toggle').outerHTML=viewSwitch();
    }else if('clear' in d){
      recent.length=0;SC.saveList('recent',[]);render(false);
    }else if('ask' in d){
      SC.closeNav();SC.AI.open('');
    }else if('filters' in d){
      const filters=container.querySelector('.filters');
      filters.hidden=!filters.hidden;
      b.setAttribute('aria-expanded',String(!filters.hidden));
    }else if(d.scroll){
      document.getElementById(d.scroll).scrollIntoView({behavior:matchMedia('(prefers-reduced-motion:reduce)').matches?'instant':'smooth'});
    }else if('signature' in d||'link' in d){
      const ok=await SC.copy(d.signature||new URL(readURL(current.id),location.href).href);
      b.innerHTML=icon(ok?'check':'x',17);
      setTimeout(()=>b.innerHTML=icon('link' in d?'link':'copy',17),1400);
    }
  });
  container.addEventListener('change',e=>{
    if(e.target.id==='version')visit(new URL('index.html?new='+e.target.value,location.href).href);
  });
  container.addEventListener('input',e=>{
    if(e.target.id!=='filter')return;
    search=e.target.value.trim();
    const hits=getEntries();
    container.querySelector('.amount').textContent=hits.length;
    document.getElementById('hits').innerHTML=renderHits(hits);
    const filters=container.querySelectorAll('.filter');
    [location.href,...Array.from(filters,a=>a.href)].forEach((href,i)=>{
      const dest=new URL(href);
      if(search)dest.searchParams.set('q',search);else dest.searchParams.delete('q');
      if(!i){
        if(!dest.search)dest.searchParams.set('cat','all');
        history.replaceState(null,'',dest);renderedURL=location.href;
      }else filters[i-1].href=dest;
    });
  });
  render(false);
})();
