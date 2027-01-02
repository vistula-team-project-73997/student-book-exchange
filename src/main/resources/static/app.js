'use strict';
const $ = selector => document.querySelector(selector);
const subjects = ['Computing','Business','Arts','Science','Languages','Other'];
const examples = [
  ['Clean Code','Robert C. Martin','Computing'],['Principles of Economics','N. Gregory Mankiw','Business'],
  ['The Story of Art','E. H. Gombrich','Arts'],['A Brief History of Time','Stephen Hawking','Science'],
  ['English Grammar in Use','Raymond Murphy','Languages'],['Design Patterns','Erich Gamma et al.','Computing'],
  ['Calculus','James Stewart','Science'],['Thinking, Fast and Slow','Daniel Kahneman','Other']
].map(([title,author,subject],i)=>({title,author,subject,quality:['Good','Like new','Fair'][i%3],id:-i-1}));
let user='', csrf='', view='browse', filter='', books=[], requests=[], sequence=0, timer;
const esc = value => String(value??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;');
const button = (action,text,id='',css='') => `<button type="button" class="${css}" data-do="${action}" data-id="${id}">${esc(text)}</button>`;
function toast(message){
  $('#toast').textContent=message;
  clearTimeout(timer);
  timer=setTimeout(()=>$('#toast').textContent='',4000);
}
async function api(path,method='GET',data){
  const login=path==='login';
  const response=await fetch('/api/'+path,{method,headers:{
    'Content-Type':login?'application/x-www-form-urlencoded':'application/json','X-CSRF-TOKEN':csrf
  },body:login?new URLSearchParams(data):JSON.stringify(data)});
  const result=await response.json().catch(()=>null);
  if(!response.ok) throw Error(result?.error && !result.status ? result.error :
    login && response.status===401?'Incorrect username or password.':
    [401,403].includes(response.status)?'Access denied. Refresh and sign in again.':
    response.status===400?'Check your entries. Fields cannot contain only spaces.':'Server unavailable. Please try again.');
  return result;
}
async function session(){
  const s=await api('session');
  user=s.handle; csrf=s.csrf;
  $('#account').textContent=user?'@'+user:'Sign in';
}
function cover(b){
  const n=subjects.indexOf(b.subject);
  const pattern=Array.from({length:8},(_,i)=>n%3===0?
    `<circle cx="${25+7*i}" cy="25" r="22"/>`:n%3===1?
    `<path d="M${i*10} 49l28 -48"/>`:
    `<ellipse cx="50" cy="25" rx="${46-i*5}" ry="${24-i*2.7}"/>`).join('');
  return `<div aria-hidden="true" class="stage ${esc(b.subject)}"><div class="cover"><strong>${esc(b.title)}</strong><svg viewBox="0 0 100 50" fill="none" stroke="currentColor">${pattern}</svg><span>${esc(b.author)}</span></div></div>`;
}
function resetSearch(){
  filter='';
  $('#query').value='';
  $('#quality').value='';
}
function showBooks(){
  const q=$('#query').value.toLowerCase().trim();
  const quality=$('#quality').value;
  const list=books.filter(b=>
    (!filter||b.subject===filter) &&
    (!quality||b.quality===quality) &&
    [b.title,b.author].some(s=>s.toLowerCase().includes(q)));
  if($('#sort').selectedIndex) list.sort((a,b)=>a.title.localeCompare(b.title));
  $('#filters').innerHTML=['',...subjects].map(s=>button('filter',s||'All books',s,s===filter?'selected':'')).join('');
  $('#results').innerHTML=(books===examples?'<p>No live listings yet. These sample covers preview the shelf. List a book to get started.</p>':'')+
    (list.length?`<div class="grid">${list.map(b=>`<button class="card" data-do="detail" data-id="${b.id}">
      ${cover(b)}<div class="info"><small>${esc(b.subject)} · ${esc(b.quality)}</small>
      <strong>${esc(b.title)}</strong><span>${esc(b.author)}</span></div></button>`).join('')}</div>`:
    '<div class="empty"><h3>No matching books</h3><p>Try another title, author, subject or condition.</p>'+button('clear','Clear filters')+'</div>');
}
function showDesk(){
  const incoming=requests.filter(r=>r.seller===user);
  const outgoing=requests.filter(r=>r.reader===user);
  function group(title,items,render){
    return `<div class="tools"><h2>${title} (${items.length})</h2></div>`+
      (items.map(render).join('')||'<p>Nothing here yet.</p>');
  }
  function row(r){
    const owner=r.seller===user;
    let actions='';
    if(r.status==='Pending') actions=owner?button('accept','Accept',r.id,'primary')+button('decline','Decline',r.id):button('cancel','Withdraw',r.id);
    if(r.status==='Accepted') actions=(owner?button('complete','Confirm handoff',r.id,'primary'):'')+button('cancel','Cancel reservation',r.id);
    return `<article class="row"><small>${r.status} · ${owner?'From @'+esc(r.reader):'To @'+esc(r.seller)}</small>
      <h3>${esc(r.title)}</h3><p>${esc(r.message)}</p>${r.pickup?'<b>Meet at '+esc(r.pickup)+'</b>':''}<div class="actions">${actions}</div></article>`;
  }
  $('#results').innerHTML='<div class="actions">'+button('desk','Refresh')+button('logout','Sign out @'+user)+'</div>'+
    group('Incoming',incoming,row)+group('Sent',outgoing,row)+group('My listings',books,b=>
      `<article class="row"><small>${b.state} · ${b.pending} pending</small><h3>${esc(b.title)}</h3><p>${esc(b.author)} · ${esc(b.quality)}</p>
      ${b.state==='Available'&&!b.pending?button('edit','Edit',b.id)+' '+button('delete','Delete',b.id,'danger'):''}</article>`);
}
async function load(next=view){
  const key=++sequence;
  view=next;
  $('#catalog').hidden=view!=='browse';
  for(const id of ['desk','browse']) $('#'+id).classList.toggle('active',view===id);
  $('#results').textContent='Loading…';
  try{
    const data=await api(view==='browse'?'books':'desk');
    if(key!==sequence)return;
    if(view==='browse'){books=data.length?data:examples;showBooks();}
    else{books=data.books;requests=data.requests;showDesk();}
  }catch(e){$('#results').innerHTML=esc(e.message)+' '+button('retry','Retry');}
}
function modal(title,body,action,label,id=''){
  $('#error').textContent='';
  $('#modal').innerHTML=`<h2>${esc(title)}</h2>`+(action?
    `<form data-action="${action}" data-id="${id}">${body}<div class="actions"><button class="primary">${label}</button></div></form>`:body);
  $('dialog').showModal();
  $('#modal input, #modal textarea')?.focus();
}
function auth(register=false){
  modal(register?'Create account':'Sign in',`
    <label>Username<input name="username" required pattern="[A-Za-z0-9_]{3,24}" maxlength="24" autocomplete="username"></label>
    <label>Password<input type="password" required name="password" minlength="10" maxlength="64" autocomplete="${register?'new':'current'}-password"></label>
    ${register?'<p>Use 3–24 letters, numbers or underscores for your public username and at least 10 characters for your password.</p>':''}
    ${button(register?'login':'register',register?'Already registered? Sign in':'Create an account')}`,register?'register':'login',register?'Create account':'Sign in');
}
function listing(b={}){
  const options=(values,current)=>values.map(v=>`<option ${v===current?'selected':''}>${v}</option>`).join('');
  modal(b.id?'Edit listing':'List a book',`
    <label>Title<input required name="title" maxlength="100" value="${esc(b.title)}"></label>
    <label>Author<input required name="author" maxlength="80" value="${esc(b.author)}"></label>
    <label>Subject<select name="subject">${options(subjects,b.subject)}</select></label>
    <label>Condition<select name="quality">${options(['Like new','Good','Fair'],b.quality)}</select></label>
    <label>Public notes<textarea name="details" maxlength="400" placeholder="Edition, markings or preferred swap. Omit private details.">${esc(b.details)}</textarea></label>`,
    'save',b.id?'Save changes':'Publish listing',b.id);
}
function details(b){
  const body=cover(b)+`<p>${esc(b.author)} · ${b.quality} · ${b.subject}</p>`;
  if(b.id<0)return modal(b.title,body+'<p>Preview only. Add your own copy to the exchange.</p>'+button('list','List a book','','primary'));
  const info=body+`<b>Listed by @${esc(b.seller)}</b><p>${esc(b.details)}</p>`;
  if(!user||user===b.seller)return modal(b.title,info+(user?button('desk','Manage on my desk'):button('auth','Sign in to request','','primary')));
  modal(b.title,info+'<label>Message to owner<textarea name="message" required maxlength="300" placeholder="Suggest a swap and when you can meet."></textarea></label>','request','Send request',b.id);
}
document.addEventListener('click',async e=>{
  const target=e.target.closest('[data-do]');
  if(!target)return;
  const {do:action,id}=target.dataset;
  const b=books.find(item=>item.id===Number(id));
  $('dialog').close();
  switch(action){
    case 'auth': return user?load('desk'):auth();
    case 'register': case 'login': return auth(action==='register');
    case 'list': return user?listing():auth();
    case 'edit': return listing(b);
    case 'detail': return details(b);
    case 'clear': resetSearch();return showBooks();
    case 'filter': filter=id;return showBooks();
    case 'desk': if(!user)return auth();return load('desk');
    case 'browse': resetSearch();return load('browse');
    case 'retry':return start();
    case 'logout':
      try{await api('logout','POST');await start();}catch(e){toast(e.message);}return;
    case 'accept':return modal('Arrange pickup','<p>Other pending requests for this book will be declined.</p><label>Public place and time<textarea required maxlength="200" name="pickup" placeholder="Library entrance, Friday at 14:00"></textarea></label>',action,'Reserve book',id);
    case 'cancel':case 'decline':case 'complete':case 'delete':
      return modal({cancel:'Cancel request?',decline:'Decline request?',complete:'Book handed over?',delete:'Delete listing?'}[action],
        '<p>'+(action==='delete'?'This removes the book and its request history.':'This action cannot be undone.')+'</p>',action,'Confirm',id);
  }
});
document.addEventListener('submit',async e=>{
  e.preventDefault();
  const form=e.target, {action,id}=form.dataset, data=Object.fromEntries(new FormData(form));
  const submit=form.querySelector('.primary');
  submit.disabled=true;
  try{
    if(['register','login'].includes(action)){
      if(action==='register')await api('register','POST',data);
      await api('login','POST',data);await session();
    }else if(action==='save')await api(id?'books/'+id:'books',id?'PUT':'POST',data);
    else if(action==='delete')await api('books/'+id,'DELETE');
    else if(action==='request')await api('books/'+id+'/requests','POST',data);
    else await api('requests/'+id,'PATCH',{action,...data});
    $('dialog').close();
    toast(({save:'Listing saved',request:'Request sent',login:'Signed in',register:'Account created'})[action]||'Desk updated');
    if(action==='save')resetSearch();
    await load(action==='save'?'browse':['register','login'].includes(action)?view:'desk');
  }catch(e){$('#error').textContent=e.message;}finally{submit.disabled=false;}
});
$('#query').oninput=$('#sort').onchange=$('#quality').onchange=showBooks;
async function start(){
  try{await session();await load('browse');}
  catch(e){$('#results').innerHTML='Connection failed. '+button('retry','Retry');}
}
start();
