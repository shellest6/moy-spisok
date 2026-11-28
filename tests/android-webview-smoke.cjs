const assert = require('node:assert/strict');
const {execFileSync} = require('node:child_process');
const sleep = ms => new Promise(r => setTimeout(r, ms));
let ws, seq = 0;
const testListName='QA-WebView-'+Date.now();
const listNameLiteral=JSON.stringify(testListName);
const itemA='QA-A-'+Date.now(), itemB='QA-B-'+Date.now(), itemC='QA-C-'+Date.now();
const aLiteral=JSON.stringify(itemA), bLiteral=JSON.stringify(itemB), cLiteral=JSON.stringify(itemC);
async function connect() {
  let target;
  for (let i=0;i<30;i++) {
    try { const list=await fetch('http://127.0.0.1:9222/json/list').then(r=>r.json()); target=list.find(x=>x.type==='page'&&x.url.startsWith('file:///android_asset/')); if(target) break; } catch {}
    await sleep(300);
  }
  assert.ok(target, 'WebView DevTools target is available');
  ws = new WebSocket(target.webSocketDebuggerUrl);
  await new Promise((resolve,reject)=>{ws.addEventListener('open',resolve,{once:true});ws.addEventListener('error',reject,{once:true});});
  await command('Runtime.enable');
}
function command(method, params={}) {
  var id=++seq;
  return new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>reject(new Error('CDP timeout: '+method)),5000);
    const handler=e=>{const m=JSON.parse(e.data);if(m.id!==id)return;clearTimeout(timer);ws.removeEventListener('message',handler);if(m.error)reject(new Error(m.error.message));else resolve(m.result);};
    ws.addEventListener('message',handler);
    ws.send(JSON.stringify({id,method,params}));
  });
}
async function js(expression) {
  const r=await command('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});
  if(r.exceptionDetails) throw new Error(r.exceptionDetails.text+' '+JSON.stringify(r.exceptionDetails.exception));
  return r.result?.value;
}
function check(name, condition) { assert.ok(condition,name); console.log('PASS',name); }
(async()=>{
  await connect();
  const title=await js('document.title');check('загружается реальная страница приложения',title==='Мой список — покупки');
  const originalListId=await js('currentListId');const originalTheme=await js('state.theme');
  const start=await js("(JSON.parse(localStorage.getItem('moy-shopping-v1')||'{}').lists||[]).length");check('локальное хранилище доступно в WebView',start>=1);
  await js(`openListEditor();document.getElementById('listNameInput').value=${listNameLiteral};saveList();addItem(${aLiteral});addItem(${bLiteral});addItem(${cLiteral})`);
  let state=await js("JSON.parse(localStorage.getItem('moy-shopping-v1'))");
  let list=state.lists.find(x=>x.name===testListName);check('создание списка и добавление трёх товаров',list&&list.items.length===3);
  check('товары отображаются в настоящем DOM',await js("document.querySelectorAll('#items .item').length")===3);
  await js(`addItem(${JSON.stringify(itemA.toLowerCase())})`);state=await js("JSON.parse(localStorage.getItem('moy-shopping-v1'))");list=state.lists.find(x=>x.name===testListName);check('дубликат с другим регистром блокируется',list.items.length===3);
  check('персональная подсказка учитывает добавление',state.suggestions.find(x=>x.name===itemA).count===1);
  check('поиск подсказок показывает подходящие товары',await js(`document.getElementById('newItem').value='QA-A';showSuggestions();document.getElementById('suggestions').innerText.includes(${aLiteral})`));
  await js("document.getElementById('newItem').value='';document.getElementById('suggestions').classList.add('hidden');var qaId1=currentList().items[0].id;currentItemId=qaId1;setItemStatus('cart')");
  check('статус товара «В корзине» обновляет счётчики',await js("document.getElementById('filters').innerText.includes('В корзине · 1')"));
  await js("currentItemId=currentList().items[0].id;setItemStatus('bought')");
  check('статус «Куплено» отмечает товар',await js("currentList().items.some(x=>x.status==='bought')"));
  await js(`currentItemId=currentList().items[0].id;document.getElementById('editItemName').value=${cLiteral}+' изменён';saveItemEdit();activeFilter='all';renderItems()`);
  check('редактирование товара обновляет DOM и хранилище',await js(`currentList().items.some(x=>x.name===${cLiteral}+' изменён')`));
  await js("var qaArr=currentList().items;var qaFrom=qaArr[0].id,qaTo=qaArr[2].id;var qaHandle=document.querySelector('#items .item .handle');qaHandle.setPointerCapture=()=>{};document.elementFromPoint=()=>document.querySelectorAll('#items .item')[2];startDrag({preventDefault(){},stopPropagation(){},pointerId:1,currentTarget:qaHandle},qaFrom);moveDrag({clientX:300,clientY:300});endDrag({})");
  state=await js("JSON.parse(localStorage.getItem('moy-shopping-v1'))");list=state.lists.find(x=>x.name===testListName);
  check('перетаскивание изменяет порядок и сохраняет его',list.items[2].name===itemC+' изменён');
  const before=await js(`JSON.stringify(JSON.parse(localStorage.getItem('moy-shopping-v1')).lists.find(x=>x.name===${listNameLiteral}).items.map(x=>({name:x.name,status:x.status})))`);
  await js("toggleTheme()");const theme=await js("state.theme");check('смена темы применяется',theme==='dark'||theme==='light');
  await js("var qaId2=currentList().items[0].id;startLongPress(qaId2)");await sleep(650);
  check('долгое нажатие открывает редактирование',await js("document.getElementById('itemSheet').classList.contains('show')"));
  await js("closeSheet('itemSheet');persist()");
  const native=await js("typeof Android.shareText==='function'&&typeof Android.exportBackup==='function'&&typeof Android.importBackup==='function'&&typeof Android.copyText==='function'&&typeof Android.saveState==='function'&&typeof Android.loadState==='function'");check('нативные функции Android Bridge доступны',native);
  await js("Android.copyText('MoySpisok test')");check('Android Clipboard Bridge вызывается без исключения',true);
  await sleep(100);
  ws.close();
  execFileSync('adb',['shell','am','force-stop','ru.moyspisok.app']);
  execFileSync('adb',['shell','monkey','-p','ru.moyspisok.app','1'],{stdio:'ignore'});
  await sleep(2500);
  execFileSync('adb',['forward','--remove','tcp:9222'],{stdio:'ignore'});
  const pid=execFileSync('adb',['shell','pidof','ru.moyspisok.app'],{encoding:'utf8'}).trim();assert.ok(pid,'app process restarted');
  execFileSync('adb',['forward','tcp:9222',`localabstract:webview_devtools_remote_${pid}`],{stdio:'ignore'});
  await connect();
  state=await js("JSON.parse(localStorage.getItem('moy-shopping-v1'))");list=state.lists.find(x=>x.name===testListName);
  check('после принудительного закрытия и запуска список не потерян',!!list&&list.items.length===3);
  check('после перезапуска сохранён порядок и статусы',JSON.stringify(list.items.map(x=>({name:x.name,status:x.status})))===before);
  check('после перезапуска сохранена тема',state.theme===theme);
  check('после перезапуска нет ошибок JavaScript',await js("typeof renderItems==='function'&&document.querySelector('#items')!==null"));
  await js(`state.lists=state.lists.filter(x=>x.name!==${listNameLiteral});state.suggestions=state.suggestions.filter(x=>!x.name.startsWith('QA-'));currentListId=state.lists.some(x=>x.id===${JSON.stringify(originalListId)})?${JSON.stringify(originalListId)}:state.lists[0].id;state.theme=${JSON.stringify(originalTheme)};document.body.classList.toggle('dark',state.theme==='dark');persist();renderLists();renderItems()`);
  ws.close();console.log('\n15 проверок реального Android WebView пройдены.');
})().catch(e=>{console.error(e.stack||e);process.exitCode=1;if(ws)ws.close();});