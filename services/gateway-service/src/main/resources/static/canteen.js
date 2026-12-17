const $ = id => document.getElementById(id);
const esc = value => String(value).replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
const money = n => '¥' + Number(n).toFixed(2);
const specials = [
  ['咖喱鸡肉饭','盖饭',16,'curry'], ['番茄炒蛋饭','盖饭',12,'egg'],
  ['红烧牛肉面','面点',18,'noodles'], ['鲜肉水饺','面点',14,'dumplings'],
  ['鲜橙气泡水','饮品',6,'soda'], ['抹茶牛乳','饮品',8,'matcha']
];
const states = {PENDING:'待接单', CONFIRMED:'制作中', COMPLETED:'已完成', CANCELLED:'已取消'};
const cart = new Map();
let session = JSON.parse(sessionStorage.getItem('canteen') || 'null');
let menu = [], orders = [], category = '全部', filter = '全部', busy = false;
const admin = () => session?.role === 'ADMIN';
const who = '小满同学';
const phone = '13800001313';

function notify(text='', warning=false) {
  $('notice').textContent = text;
  $('notice').hidden = !text;
  $('notice').className = warning ? 'warn' : '';
}
async function api(path, body, method = body ? 'POST' : 'GET') {
  const headers = {'Content-Type':'application/json'};
  if (session) headers.Authorization = 'Bearer ' + session.accessToken;
  const res = await fetch('/api/' + path, {headers, method, body:JSON.stringify(body), signal:AbortSignal.timeout(12000)});
  if (res.status === 401 && session) {
    sessionStorage.removeItem('canteen');
    location.reload();
    throw Error('登录已过期，请重新登录');
  }
  if (!res.ok) throw Error(({401:'密码不正确',403:'当前账号没有此权限',409:'订单状态或菜品已变化，请刷新'})[res.status] || '请求失败（' + res.status + '），请刷新后重试');
  return res.status === 204 ? null : res.json();
}
async function run(fn) {
  if (busy) return;
  busy = true;
  notify();
  try { await fn(); }
  catch (e) {
    const msg = e.name === 'TimeoutError' || e instanceof TypeError ? '网络异常，请先刷新订单确认操作结果。' : e.message;
    if ($('login').open) $('error').textContent = msg;
    else notify(msg,true);
  } finally { busy = false; }
}
function showLogin() {
  $('error').textContent = '';
  $('login').showModal();
  $('password').focus();
}
$('close').onclick = () => $('login').close();
$('account').onclick = () => {
  if (!session) return showLogin();
  sessionStorage.removeItem('canteen');
  location.reload();
};
$('credentials').onsubmit = event => {
  event.preventDefault();
  run(async () => {
    const result = await api('auth/login',{username:$('role').value,password:$('password').value});
    $('password').value = '';
    session = result;
    sessionStorage.setItem('canteen',JSON.stringify(session));
    $('login').close();
    await init();
  });
};
function chips(id, values, selected, action) {
  $(id).innerHTML = values.map(v => '<button class="'+(v===selected?'active':'')+'">'+esc(v)+'</button>').join('');
  $(id).onclick = e => { if (e.target.matches('button') && !busy) action(e.target.textContent); };
}
function step(i) {
  const n = cart.get(i) || 0;
  const name = esc(menu[i].name);
  return '<div class="step">'+ (n ? '<button aria-label="减少'+name+'" data-minus="'+i+'">−</button>'+n : '') +
    '<button aria-label="添加'+name+'" data-plus="'+i+'" '+(n>=20?'disabled':'')+'>+</button></div>';
}
function drawMenu() {
  chips('categories',['全部','盖饭','面点','饮品'],category,v => {category=v; drawMenu();});
  $('menu').innerHTML = menu.map((d,i) => category!=='全部' && category!==d.category ? '' :
    '<article><img alt="" src="/food/'+d.art+'.svg"><div class="info"><h3>'+esc(d.name)+'</h3><div class="row"><strong>¥'+Number(d.price)+'</strong>'+step(i)+'</div></div></article>'
  ).join('') || '<div class="empty">暂无菜品，请管理员在接单页补齐示例菜单。</div>';
  let total=0, count=0, rows='';
  for (const [i,n] of cart) {
    const d=menu[i];
    total+=d.price*n;
    count+=n;
    rows+='<div class="row"><div>'+esc(d.name)+'<small>'+money(d.price*n)+'</small></div>'+step(i)+'</div>';
  }
  $('basket').innerHTML = rows || '<div class="empty"><svg width="94" height="66" viewBox="0 0 94 66" fill="none" stroke="#719786" stroke-width="3"><ellipse cx="47" cy="57" rx="36" ry="5" stroke="none" fill="#e6f1e9"/><path d="M13 26h68q-5 26-34 29Q19 52 13 26Z" fill="#f5faf7"/><path d="m52 24 30-20M64 24 89 9M32 38q15 12 30 0"/></svg>餐盘还是空的<br>点菜品旁的 ＋ 加入餐盘</div>';
  $('count').textContent = count ? count+' 份' : '';
  $('total').textContent=money(total);
  $('submit').disabled=!count;
  $('submit').textContent=session?'提交订单':'登录后下单';
}
$('shop').addEventListener('click',e => {
  const {plus,minus}=e.target.dataset;
  if (busy || (plus===undefined && minus===undefined)) return;
  const i=Number(plus??minus), n=(cart.get(i)||0)+(plus===undefined?-1:1);
  if (n>0) cart.set(i,n); else cart.delete(i);
  drawMenu();
});

async function loadMenu(seed=false) {
  const all=await api('dishes');
  menu=[];
  for (const [name,category,price,art] of specials) {
    let dish=all.find(d => d.name===name && d.category===category);
    if (!dish && seed) dish=await api('dishes',{name,category,price,available:true});
    if (dish?.available) menu.push({...dish,art});
  }
  drawMenu();
}
async function findCustomerId(create) {
  const existing=(await api('customers')).find(c=>c.name===who && c.phone===phone);
  if (existing) return existing.id;
  if (create) return (await api('customers',{name:who, phone})).id;
}
$('submit').onclick = () => run(async () => {
  if (!session) return showLogin();
  if (!cart.size || admin()) return;
  const customerId=await findCustomerId(true);
  const items=Array.from(cart,([i,quantity])=>({dishId:menu[i].id,quantity}));
  const order=await api('orders',{customerId,items});
  cart.clear();
  drawMenu();
  filter='全部';
  notify('下单成功，取餐号 '+order.id.slice(0,6).toUpperCase()+'。请到一食堂 3 号窗口取餐。');
  await showOrders();
});
function drawOrders() {
  chips('filters',['全部',...Object.values(states)],filter,v=>{filter=v;drawOrders();});
  $('list').innerHTML=orders.map((o,i)=>{
    if (filter!=='全部' && states[o.status]!==filter) return '';
    let action='', label='';
    if (o.status==='PENDING') {action=admin()?'confirm':'cancel'; label=admin()?'接单':'取消订单';}
    if (o.status==='CONFIRMED' && admin()) {action='complete'; label='完成订单';}
    return '<article class="order"><div class="row"><h3>取餐号 '+esc(o.id.slice(0,6).toUpperCase())+
      '</h3><time>'+new Date(o.createdAt).toLocaleString('zh-CN')+'</time><span class="badge '+esc(o.status)+'">'+esc(states[o.status])+
      '</span></div><p>'+o.items.map(d=>esc(d.dishName)+' × '+Number(d.quantity)).join('　')+'</p><div class="row"><strong>'+
      money(o.totalPrice)+'</strong>'+(action?'<button class="primary" data-index="'+i+'" data-action="'+action+'">'+label+'</button>':'')+'</div></article>';
  }).join('') || '<div class="empty">暂无相关订单</div>';
}
async function showOrders() {
  if (!session) return showLogin();
  const id=await findCustomerId(false);
  orders=id?(await api('orders')).filter(o=>o.customerId===id).sort((a,b)=>Date.parse(b.createdAt)-Date.parse(a.createdAt)):[];
  $('shop').hidden=true;
  $('orders').hidden=false;
  $('tools').hidden=!admin();
  $('title').textContent=admin()?'窗口接单':'我的订单';
  tabs();
  drawOrders();
}
$('list').onclick=e=>run(async()=>{
  const {index,action}=e.target.dataset;
  if (!action) return;
  const path='orders/'+encodeURIComponent(orders[index].id);
  if (action==='cancel') {
    if (!confirm('确定取消这笔订单吗？')) return;
    await api(path,undefined,'DELETE');
  } else await api(path+'/'+action,{});
  await showOrders();
});
$('refresh').onclick=()=>run(showOrders);
$('seed').onclick=()=>run(async()=>{await loadMenu(true);notify('菜单已就绪，共 '+menu.length+' 道可售菜品。');});
function tabs() {
  chips('tabs',admin()?['窗口接单']:['点餐','我的订单'],admin()?'窗口接单':$('shop').hidden?'我的订单':'点餐',v=>run(async()=>{
    if(v==='点餐') {
      $('orders').hidden=true;
      $('shop').hidden=false;
      tabs();
    } else await showOrders();
  }));
}
async function init() {
  $('account').textContent=session?(admin()?'管理员':'顾客')+' · 退出':'登录';
  tabs();
  if (admin()) return showOrders();
  if (menu.length) drawMenu(); else await loadMenu();
}
run(init);
