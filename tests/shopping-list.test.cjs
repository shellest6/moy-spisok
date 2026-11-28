const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');
const html = fs.readFileSync('app/src/main/assets/index.html', 'utf8');
const source = html.match(/<script>([\s\S]*?)<\/script>/)[1];
function harness(seed = {}, nativeSeed = null) {
  const store = new Map(Object.entries(seed));
  const els = new Map();
  const mk = () => ({ innerHTML:'', textContent:'', value:'', style:{}, dataset:{}, download:'', href:'',
    classList:{ add(){}, remove(){}, toggle(){}, contains(){return false;} },
    focus(){}, click(){}, setPointerCapture(){}, closest(){return {classList:{add(){},remove(){}}}} });
  const document = {
    body: mk(),
    getElementById(id){ if(!els.has(id)) els.set(id,mk()); return els.get(id); },
    querySelectorAll(sel){ if(sel==='.page') return Array.from({length:4},mk); if(sel==='.bottom button') return Array.from({length:4},mk); if(sel==='.item.dragging') return [{classList:{remove(){}}}]; return []; },
    createElement(){return mk();},
    elementFromPoint(){return {dataset:{itemId:dragTarget},closest(){return {dataset:{itemId:dragTarget}}}};}
  };
  let dragTarget = null;
  const localStorage = {getItem:k=>store.has(k)?store.get(k):null,setItem:(k,v)=>store.set(k,String(v)),removeItem:k=>store.delete(k)};
  const native = {exported:null,importCalled:false,shared:null,copied:null,savedState:nativeSeed,
    loadState(){return this.savedState;},saveState(x){this.savedState=x;},exportBackup(x){this.exported=x;},importBackup(){this.importCalled=true;},shareText(x){this.shared=x;},copyText(x){this.copied=x;}};
  const window = {Android:native,scrollTo(){}};
  const context = vm.createContext({document,localStorage,window,Android:native,console,Blob,URL:{createObjectURL(){return 'blob:test'}},setTimeout,clearTimeout,Date,Math,JSON,encodeURIComponent,decodeURIComponent,dragTarget:null});
  vm.runInContext(source, context);
  return {context,store,els,native,setDragTarget(v){dragTarget=v;},getState(){return vm.runInContext('JSON.parse(JSON.stringify(state))',context);},call(code){return vm.runInContext(code,context);},el(id){return document.getElementById(id);}};
}
let checks=0;
function test(name,fn){try{fn();checks++;console.log('PASS',name);}catch(e){console.error('FAIL',name,'\n',e.stack);process.exitCode=1;}}
const h=harness();
test('первый запуск создаёт один пустой список и каталог подсказок',()=>{const s=h.getState();assert.equal(s.lists.length,1);assert.equal(s.lists[0].name,'Покупки');assert.ok(s.suggestions.some(x=>x.name==='Молоко'));});
test('добавление товара сохраняет его и увеличивает счётчик подсказки',()=>{h.call("addItem('Молоко')");let s=h.getState();assert.equal(s.lists[0].items[0].name,'Молоко');assert.equal(s.suggestions.find(x=>x.name==='Молоко').count,1);assert.ok(h.native.savedState);assert.match(h.el('items').innerHTML,/Молоко/);});
test('дубликат товара не добавляется с другим регистром',()=>{h.call("addItem('молоко')");assert.equal(h.getState().lists[0].items.length,1);});
test('повторная покупка увеличивает частоту персональной подсказки',()=>{h.call("addItem('Хлеб')");const id=h.getState().lists[0].items.find(x=>x.name==='Молоко').id;h.call(`currentItemId='${id}';setItemStatus('bought')`);h.call("addItem('Молоко')");assert.equal(h.getState().suggestions.find(x=>x.name==='Молоко').count,2);});
test('товар переключается Нужно купить → В корзине → Куплено → Нужно купить',()=>{const id=h.getState().lists[0].items.find(x=>x.name==='Молоко').id;h.call(`cycleStatus('${id}')`);assert.equal(h.getState().lists[0].items.find(x=>x.id===id).status,'cart');h.call(`cycleStatus('${id}')`);assert.equal(h.getState().lists[0].items.find(x=>x.id===id).status,'bought');h.call(`cycleStatus('${id}')`);assert.equal(h.getState().lists[0].items.find(x=>x.id===id).status,'need');});
test('фильтры показывают нужный статус и все товары',()=>{const id=h.getState().lists[0].items.find(x=>x.name==='Молоко').id;h.call(`currentItemId='${id}';setItemStatus('cart')`);h.call("activeFilter='cart';renderItems()");assert.match(h.el('items').innerHTML,/В корзине/);h.call("activeFilter='all';renderItems()");assert.match(h.el('items').innerHTML,/Молоко/);});
test('редактирование товара меняет название',()=>{const id=h.getState().lists[0].items[0].id;h.call(`currentItemId='${id}';document.getElementById('editItemName').value='Хлеб цельнозерновой';saveItemEdit()`);assert.ok(h.getState().lists[0].items.some(x=>x.name==='Хлеб цельнозерновой'));});
test('удаление товара удаляет только выбранный товар',()=>{const s=h.getState(),id=s.lists[0].items[0].id;h.call(`currentItemId='${id}';deleteItem()`);assert.equal(h.getState().lists[0].items.length,s.lists[0].items.length-1);});
test('создание второго списка и переключение между списками',()=>{h.call("openListEditor();document.getElementById('listNameInput').value='Дом';saveList()");assert.equal(h.getState().lists.length,2);assert.equal(h.getState().lists[0].name,'Дом');h.call(`selectList('${h.getState().lists[1].id}')`);assert.equal(h.getState().currentListId,h.getState().lists[1].id);});
test('переименование списка сохраняется',()=>{h.call("openListEditor(currentListId);document.getElementById('listNameInput').value='Магазин';saveList()");assert.equal(h.getState().lists[1].name,'Магазин');});
test('дублирование списка копирует товары с новыми идентификаторами',()=>{h.call("addItem('Кофе')");const before=h.getState().lists[1];h.call('duplicateCurrentList()');const copy=h.getState().lists[0];assert.equal(copy.items.length,before.items.length);assert.notEqual(copy.id,before.id);if(copy.items.length)assert.notEqual(copy.items[0].id,before.items[0].id);});
test('удаление списка не удаляет последний оставшийся список',()=>{const n=h.getState().lists.length;h.call('deleteCurrentList()');assert.equal(h.getState().lists.length,n-1);h.call('deleteCurrentList()');assert.equal(h.getState().lists.length,1);const remaining=h.getState().lists[0].id;h.call('deleteCurrentList()');assert.equal(h.getState().lists.length,1);assert.equal(h.getState().lists[0].id,remaining);});
test('перетаскивание меняет порядок товаров',()=>{h.call("addItem('Первый')");h.call("addItem('Второй')");h.call("addItem('Третий')");let ids=h.getState().lists[0].items.map(x=>x.id);const id=ids[0],target=ids[2],expected=ids.slice();expected.splice(0,1);expected.splice(2,0,id);h.setDragTarget(target);h.call(`startDrag({preventDefault(){},stopPropagation(){},pointerId:1,currentTarget:{setPointerCapture(){},closest(){return {classList:{add(){}}}}}},'${id}')`);h.call(`moveDrag({clientX:1,clientY:1})`);h.call('endDrag({})');let after=h.getState().lists[0].items.map(x=>x.id);assert.deepEqual(after,expected);});
test('состояние сохраняется в localStorage и восстанавливается в новом контексте',()=>{h.call('persist()');const restarted=harness(Object.fromEntries(h.store));const s=restarted.getState();assert.equal(s.lists.length,1);assert.ok(s.lists[0].items.some(x=>x.name==='Первый'));assert.equal(restarted.el('currentListName').textContent,s.lists[0].name);});
test('нативная копия восстанавливает более свежие данные при отставшем localStorage',()=>{const latest=JSON.parse(h.native.savedState);const stale={...latest,updatedAt:1,lists:[{id:'stale',name:'Устаревшее',items:[]}]};const seed=Object.fromEntries(h.store);seed['moy-shopping-v1']=JSON.stringify(stale);const restarted=harness(seed,h.native.savedState);assert.ok(restarted.getState().lists.some(l=>l.items.some(i=>i.name==='Первый')));assert.notEqual(restarted.getState().lists[0].id,'stale');});
test('резервная копия отправляется в Android bridge',()=>{h.call('backup()');assert.ok(h.native.exported);const data=JSON.parse(h.native.exported);assert.equal(data.format,'moy-shopping-v1');assert.ok(data.state.lists.length);});
test('восстановление из резервной копии возвращает список и товары',()=>{const backup=h.native.exported;h.call("state.lists=[{id:'temporary',name:'Временный',items:[]}];state.currentListId='temporary';persist()");h.call(`window.importBackupData(${JSON.stringify(backup)})`);assert.ok(h.getState().lists.some(x=>x.items.some(i=>i.name==='Первый')));});
test('Android bridge получает текст списка для отправки',()=>{h.call('shareCurrentList()');assert.ok(h.native.shared);assert.match(h.native.shared,/Мой|Магазин|Кофе|Первый|Второй|Третий/);});
test('копирование СБП вызывает нативный clipboard bridge',()=>{h.call('copySBP()');assert.equal(h.native.copied,'+79501805835');});
test('добавление из персональной подсказки переносит товар в список',()=>{h.call("openSuggestion('Экзотический сыр');addSuggestedToList()");assert.ok(h.getState().lists[0].items.some(x=>x.name==='Экзотический сыр'));});
test('удаление подсказки не удаляет уже добавленный товар',()=>{h.call("openSuggestion('Экзотический сыр');forgetSuggestion()");assert.ok(!h.getState().suggestions.some(x=>x.name==='Экзотический сыр'));assert.ok(h.getState().lists[0].items.some(x=>x.name==='Экзотический сыр'));});
test('сброс подсказок восстанавливает стандартный каталог',()=>{h.call('resetSuggestions()');assert.ok(h.getState().suggestions.some(x=>x.name==='Молоко'));assert.equal(h.getState().suggestions.some(x=>x.name==='Экзотический сыр'),false);});
test('пустое название списка не создаёт новый список',()=>{const n=h.getState().lists.length;h.call("openListEditor();document.getElementById('listNameInput').value='   ';saveList()");assert.equal(h.getState().lists.length,n);});
test('пустой товар не добавляется',()=>{const n=h.getState().lists[0].items.length;h.call("addItem('   ')");assert.equal(h.getState().lists[0].items.length,n);});
test('невалидная резервная копия не ломает текущее состояние',()=>{const before=h.getState().lists.length;h.call("window.importBackupData('{broken')");assert.equal(h.getState().lists.length,before);});
test('переключение темы сохраняется',()=>{const before=h.getState().theme;h.call('toggleTheme()');assert.notEqual(h.getState().theme,before);const restarted=harness(Object.fromEntries(h.store));assert.equal(restarted.getState().theme,h.getState().theme);});
const old={notes:[{type:'shopping',title:'Старые покупки',todos:[{text:'Молоко',done:false},{text:'Сыр',done:true}]}]};
const migrated=harness({'moy-notes-v1':JSON.stringify(old)});
test('миграция старого формата переносит товары и статусы',()=>{const s=migrated.getState(),l=s.lists.find(x=>x.name==='Старые покупки');assert.ok(l);assert.equal(l.items.length,2);assert.equal(l.items.find(x=>x.name==='Молоко').status,'need');assert.equal(l.items.find(x=>x.name==='Сыр').status,'bought');});
console.log(`\n${checks} проверок пройдено.`);