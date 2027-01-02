// Run with node docs/check_assistant.js. No DOM, credentials or network required.
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const vm = require("node:vm");

const env = vm.createContext({window: {}, document: {addEventListener() {}}});
for (const file of ["data/syntax", "data/examples", "data/code_i18n", "assets/search_ai"]) {
  const source = fs.readFileSync(path.join(__dirname, file + ".js"), "utf8");
  // Expose just the private, synchronous answer function to this test context.
  vm.runInContext(source.replace("  SC.AI = {", "  SC.answer = generateSmartAnswer; SC.AI = {"), env);
}
const {SC, SC_DOCS: docs} = env.window;
SC.tr = value => typeof value === "string" ? value : value[SC.lang];
SC.localizeCode = value => docs.localizeCode(value, SC.lang);
SC.localizeSyntax = value => docs.localizeSyntax(value, SC.lang);
const start = fs.readFileSync(path.join(__dirname, "start.html"), "utf8");
let count = 0;
function ask(ru, en, topic, pattern) {
  const question = SC.lang === "ru" ? ru : en;
  const answer = SC.answer(question);
  assert.equal(answer.refs[0]?.id, topic, question);
  if (pattern) assert.match(answer.code, pattern, question);
  if (answer.guide) assert.ok(start.includes('id="' + answer.guide + '"'), answer.guide);
  count++;
  return answer;
}
for (SC.lang of ["ru", "en"]) {
  ask("Приветствие при входе игрока", "Greet the player on join", "event-join", /^on join:\n\tsend .*%player%/);
  ask("Показать здоровье в HUD", "Show health in a HUD", "hud-create", /value health max max_health .*size 160x12/);
  ask("Выдать меч по команде", "Give a sword with a command", "struct-command", /give player iron_sword 1/);
  ask("При первом входе выдать железный меч и 16 хлеба", "On first join give iron sword and 16 bread", "event-first-join", /give player bread 16/);
  const sound = ask("Добавь звук и кд 5 секунд", "Add sound and cooldown 5 seconds", "event-first-join", /play sound/);
  assert.ok(sound.refs.some(e => e.id === "eff-sound"));
  const edit = ask("Убери звук", "Remove sound", "event-first-join", /wait 5 seconds/);
  assert.doesNotMatch(edit.code, /play sound/);
  assert.ok(!edit.refs.some(e => e.id === "eff-sound"));
  ask("Плейсхолдеры on kill", "On kill placeholders", "event-kill");
  assert.match(ask("А какие плейсхолдеры?", "What about placeholders?", "event-kill").text, /%victim%/);
  ask("Как открыть Studio", "How to open Studio", "cmd-journal", /F3/);
  ask("Совместное редактирование", "Collaborative editing", "cfg-studioLiveEdit", /liveEdit = true/);
  ask("Как включить эффект команды", "How to enable effect commands", "cmd-effect-commands", /\?heal player/);
  ask("Как скрыть элемент HUD", "Hide HUD element", "hud-show-hide", /hide hud element/);
  ask("Как обновить текст HUD", "How to change HUD text", "hud-set-text", /set text of hud/);
  ask("При нажатии клавиши k открыть меню", "On key k open menu", "eff-open-screen", /^on key k:\n\topen screen/);
  ask("/sc spawn", "/sc summon", "cmd-summon", /gecko:cyber_guardian/);
  ask("Что такое %player%", "What is %player%", "ph-player");
  ask("Запретить прыгать если игрок маг", "Prevent jumping if player is a mage", "event-jump", /^$/);
  ask("Запретить спринт если стамины нет", "Prevent sprinting if stamina is zero", "event-sprint", /if attribute "stamina" of player <= 0:\n\t\tcancel event/);
  ask('При входе сообщение "огонь и звук"', 'On join send "fire and sound"', "event-join", /^on join:\n\tsend "[^"]+" to player$/);
}
console.log("Assistant OK (" + count + " prompts, RU/EN)");
