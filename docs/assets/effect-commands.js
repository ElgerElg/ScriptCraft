// Effect commands are sent one at a time. Copying a group into chat would be misleading.
(() => {
  const {label:t, esc, tr, icon} = SC;
  const host = document.getElementById('effect-command-example');
  if (!host) return;
  const commands = [
    ['?heal player', 'Восстановить своё здоровье', 'Heal yourself'],
    ["?set player's gamemode to creative", 'Перейти в творческий режим', 'Switch to creative mode'],
    ['?give player effect night_vision for 600 seconds', 'Получить ночное зрение на 10 минут', 'Get night vision for 10 minutes'],
    [{ru:'?send title "Тест" to "Steve"', en:'?send title "Test" to "Steve"'}, 'Показать заголовок игроку Steve', 'Show Steve a title'],
    ['?heal players in radius 10 of player', 'Вылечить игроков в радиусе 10 блоков', 'Heal players within 10 blocks'],
    [{ru:'?send "привет" to targeted player', en:'?send "hello" to targeted player'}, 'Написать игроку под прицелом', 'Message the player under the crosshair'],
    ['?give @a[distance=..20] diamond 1','Выдать по алмазу игрокам в радиусе 20 блоков','Give each player within 20 blocks a diamond'],
    ['?set {coins::Steve} to 100','Записать 100 в переменную монет Steve','Set Steve’s coins variable to 100']
  ];
  function render(){
    host.innerHTML = SC.codeBlock(`[effectCommands]
enableEffectCommands = true
effectCommandToken = "?"
effectCommandsRequireOp = true`, 'toml','scriptcraft/config.toml') +
      `<p>${SC.inline(t("На новом сервере функция включена. Если вы меняли конфигурацию, выполните `/sc reload config`. Для доступа нужен уровень оператора 2 или право `scriptcraft.effectcommands`. Оставьте проверку прав включённой.","New servers enable this feature by default. After editing the config, run `/sc reload config`. Use operator level 2 or the `scriptcraft.effectcommands` permission. Keep permission checks enabled."))}</p>
      <div class="effects-grid">${commands.map(([cmd,ru,en])=>`<div class="effect-row">
      <div><strong>${t(ru,en)}</strong><code>${SC.highlight(tr(cmd),'sc')}</code></div>
      <button type="button" class="btn copy" title="${esc(SC.t('copy'))}" aria-label="${esc(SC.t('copy')+' '+tr(cmd))}" data-code="${esc(tr(cmd))}">${SC.t('copy')}</button></div>`).join('')}</div>
      <p>${SC.inline(t("Используйте по одной строке. Замените `Steve` на ник игрока. Если вы сменили префикс, подставьте его вместо `?`. Блоки `if`, `loop` и `open screen` пишите в файле `.sc`.","Send one line at a time. Replace `Steve` with the player's name and `?` with your configured prefix. Write blocks such as `if`, `loop` and `open screen` in a `.sc` file."))}</p>
      <a class="effect-ref" href="index.html#cmd-effect-commands">${t('Справка по эффект-командам','Effect command reference')} ${icon('arrow-right',15)}</a>`;
  }
  render();
  document.addEventListener('sc:lang',render);
})();
