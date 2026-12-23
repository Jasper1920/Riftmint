'use strict'
const $=id=>document.getElementById(id)
const paths={
versions:'M12 16V3m-5 5 5-5 5 5M4 13v7h16v-7',library:'M12 3 2 8l10 5 10-5zM2 12l10 5 10-5M2 16l10 5 10-5',home:'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
terminal:'M3 5h18v14H3zM7 9l3 3-3 3m6 0h4',
pulse:'M2 12h5l3-9 4 18 3-9h5',
users:'M15 21v-2a5 5 0 0 0-5-5H7a5 5 0 0 0-5 5v2 M12.5 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0 M16 4a4 4 0 0 1 0 7m2 4q4 1 4 6',
clock:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M12 6v6l4 2',
refresh:'M20 10a8 8 0 1 0-1 7M20 4v6h-6',
copy:'M8 8h13v13H8zM15 5V3H3v12h2',
pause:'M8 5v14M16 5v14',play:'M6 4l14 8-14 8z',stop:'M5 5h14v14H5z',
trash:'M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7m4-7v7',
expand:'M3 9V3h6m6 0h6v6m0 6v6h-6m-6 0H3v-6',shrink:'M9 3v6H3m18 0h-6V3M9 21v-6H3m18 0h-6v6',
server:'M3 3h18v7H3zM3 14h18v7H3zM7 6v1m0 10v1',
send:'M3 3l18 9-18 9 3-9zm3 9h14',
cpu:'M5 5h14v14H5zM9 9h6v6H9zM9 2v3m6-3v3M9 19v3m6-3v3M2 9h3m-3 6h3m14-6h3m-3 6h3',
memory:'M2 5h20v12H2zM6 9v4m4-4v4m4-4v4m4-4v4M6 20h12',
gauge:'M3 18a10 10 0 1 1 18 0H3zM12 14l5-6'}
const icon=k=>'<svg viewBox="0 0 24 24" aria-hidden="true"><path d="'+paths[k]+'"/></svg>'
document.querySelectorAll('[data-i]').forEach(i=>i.innerHTML=icon(i.dataset.i))
let data={},seq=0,last=0,history=[],lines=[],tab='',busy=false,waiting=false,timer,toastTimer,paused=false,online=false
const metrics=[['cpu','CPU 使用率','#f3b860','%',1],['memory','堆内存','#70adff','GiB',2],['pulse','服务端 TPS','#52dcb1','TPS',2],['clock','平均耗时','#af93fb','ms',2]]
metrics.forEach(([key,name,c])=>{
 let el=document.createElement('article')
 el.className='card';el.style.setProperty('--tone',c)
 el.innerHTML='<div class="metric"><i>'+icon(key)+'</i>'+name+'</div><strong>—</strong><span></span><canvas></canvas>'
 $('cards').append(el)
})
const cards=[...document.querySelectorAll('.card')]
function draw(){
 if(!['home','monitor'].includes(tab)||document.hidden)return
 const n=tab==='home'?60:+$('range').value,now=data.now||Date.now()
 cards.forEach((card,i)=>{
  let canvas=card.querySelector('canvas'),w=canvas.clientWidth,h=canvas.clientHeight
  if(!w||!h)return
  const dpr=Math.min(2,devicePixelRatio)
  canvas.width=Math.round(w*dpr);canvas.height=Math.round(h*dpr)
  const ctx=canvas.getContext('2d');ctx.scale(dpr,dpr)
  const a=history.filter(v=>now-v[0]<=n*1000&&v[i+1]!=null)
  const values=a.map(x=>x[i+1]),hi=Math.max(...values,0.01),lo=Math.min(...values,hi)
  let ceil=[100,data.limit||8,20,50][i],bottom=0
  if(tab==='home'){bottom=Math.max(0,lo-(hi-lo)*.25-[.15,.05,.1,.05][i]);ceil=hi+(hi-bottom)*.2}
  else{
   ceil=Math.max(ceil,Math.ceil(hi));ctx.font='11px Segoe UI';ctx.fillStyle='#94a2b5'
   for(let k=0;k<=4;k++){const y=12+(h-24)*k/4;ctx.fillText(+(ceil*(4-k)/4).toFixed(1),9,y+4);ctx.fillStyle='#262e3c';ctx.fillRect(42,y,w-56,1);ctx.fillStyle='#94a2b5'}
  }
  const c=metrics[i][2],gradient=ctx.createLinearGradient(0,0,0,h)
  gradient.addColorStop(0,c+'4d');gradient.addColorStop(1,c+'02')
  let group=[]
  function stroke(){
   if(!group.length)return
   const path=new Path2D(),[x,y]=group[0];path.moveTo(x,y)
   for(const p of group)path.lineTo(...p)
   const end=group.at(-1);ctx.strokeStyle=c;ctx.lineWidth=1.65;ctx.lineJoin='round';ctx.stroke(path)
   path.lineTo(end[0],h);path.lineTo(x,h);path.closePath();ctx.fillStyle=gradient;ctx.fill(path);group=[]
  }
  let before=0
  for(const v of a){
   if(v[0]-before>2500)stroke()
   before=v[0];const full=tab==='monitor',margin=full?12:5
   let x=w-(full?14:0)-(now-v[0])/(n*1000)*(w-(full?56:0))
   let y=h-margin-(v[i+1]-bottom)/(ceil-bottom)*(h-2*margin)
   group.push([x,y])
  }
  stroke()
 })
}
function toast(t){$('toast').textContent=t;$('toast').style.display='block';clearTimeout(toastTimer);toastTimer=setTimeout(()=>$('toast').style.display='none',3000)}
function go(){
 let titles={home:'服务器概览',console:'实时控制台',monitor:'性能监控',players:'在线玩家',versions:'版本发布',library:'资源库'}
 tab=location.hash.slice(1);if(!Object.hasOwn(titles,tab))tab='home'
 document.body.classList.remove('home','console','monitor','players','versions','library');document.body.classList.add(tab)
 $('title').textContent=titles[tab]
 document.querySelectorAll('nav button').forEach(b=>{b.title=titles[b.dataset.tab];b.classList.toggle('active',tab===b.dataset.tab)})
 $('expand').innerHTML='<i>'+icon(tab==='console'?'shrink':'expand')+'</i>'
 $('expand').title=tab==='console'?'返回概览':'展开控制台'
 draw();scroll();window.repoLoad?.()
}
function scroll(){if(!paused)$('logs').scrollTop=$('logs').scrollHeight}
document.querySelectorAll('[data-tab]').forEach(b=>b.onclick=()=>location.hash=b.dataset.tab)
$('expand').onclick=()=>location.hash=tab==='console'?'home':'console'
onhashchange=go;onresize=draw;$('range').onchange=draw
function row(s){
 const parsed=s.match(/^\[([\d:.]+)\]\s+\[(?:.*?\/)?(INFO|WARN|ERROR|DEBUG|TRACE|FATAL)\]\s*(?:\[[^\]]*\]:?\s*)?(.*)$/)
 const type=parsed?parsed[2]:s.startsWith('> ')?'CMD':'INFO'
 if($('filter').value&&type!==$('filter').value)return
 const div=document.createElement('div');div.className=type;div.title=s
 const time=document.createElement('time');time.textContent=parsed?parsed[1].slice(0,8):'--:--:--'
 const tag=document.createElement('b');tag.textContent=type
 div.append(time,tag,document.createTextNode(parsed?parsed[3]:s));return div
}
function append(list){
 if(paused)return
 let frag=document.createDocumentFragment()
 for(const s of list){let el=row(s);if(el)frag.append(el)}
 const l=$('logs');l.append(frag);while(l.children.length>500)l.firstChild.remove();scroll()
}
function renderLines(){$('logs').replaceChildren();append(lines)}
function pause(p){paused=p;$('pause').innerHTML='<i>'+icon(p?'play':'pause')+'</i>';$('pause').classList.toggle('selected',p);$('pause').title=p?'恢复滚动':'暂停滚动';if(!p)renderLines()}
$('pause').onclick=()=>pause(!paused)
$('logs').onwheel=e=>{if(e.deltaY<0&&!paused)pause(true)}
$('filter').onchange=()=>pause(false);$('clear').onclick=()=>{lines=[];pause(false)}
let labels={online:'运行中',starting:'启动中',stopping:'正在保存',off:'已停止',error:'异常退出'}
function buttons(){
 const on=data.state==='online',off=['off','error'].includes(data.state)
 $('power').innerHTML='<i>'+icon(off?'play':'stop')+'</i>'+(off?'启动服务器':data.state==='stopping'?'正在停服':'停止服务器')
 $('power').disabled=!online||busy||(!off&&!on&&data.state!=='starting')
 $('restart').disabled=$('send').disabled=$('cmd').disabled=!online||busy||!on
}
function clock(ms){return [ms/3600000,ms/60000%60,ms/1000%60].map(v=>String(Math.floor(v)).padStart(2,'0')).join(':')}
function show(v){
 if(data.epoch&&data.epoch!==v.epoch){seq=last=0;lines=[];history=[];data={};renderLines();return}
 data=v;online=true;document.body.classList.remove('lost');$('connected').textContent='管理器已连接'
 seq=v.seq;last=v.sample
 if(v.history.length){history.push(...v.history);history=history.slice(-600)}
 if(v.lines.length){lines.push(...v.lines);lines=lines.slice(-900);append(v.lines)}
 $('state').textContent=labels[v.state];$('state').className=v.state
 $('clock').textContent=new Date(v.now).toLocaleTimeString('zh-CN',{hour12:false})+' · 本机'
 const pop=v.online<0?'—':v.online
 $('people').textContent=$('total').textContent=pop+' / '+v.max;$('count').textContent=pop
 cards.forEach((card,i)=>{
  const val=[v.cpu,v.heap,v.tps,v.mspt][i]
  card.querySelector('strong').textContent=val==null?'—':val.toFixed(metrics[i][4])
  card.querySelector('span').textContent=i===1?'/ '+v.limit+' GiB':metrics[i][3]
 })
 const facts=[['运行时间',v.started?clock(v.now-v.started):'—'],['服务器地址',v.address],['进程 PID',v.pid||'—'],['Java 版本','Java 21'],['网络范围','仅本机']]
 $('facts').replaceChildren(...facts.map(([k,x])=>{const d=document.createElement('div');d.className='row';let b=document.createElement('b');b.textContent=x;d.append(k,b);return d}))
 $('roster').replaceChildren()
 if(!v.players)$('roster').textContent=v.online===0?'暂无在线玩家':'等待玩家数据'
 else for(const name of v.players.split(',')){const p=document.createElement('p');p.textContent=name;$('roster').append(p)}
 buttons();draw()
}
const headers={'X-Riftmint':'1'}
async function poll(){
 clearTimeout(timer);if(document.hidden||waiting)return
 waiting=true
 try{
  const res=await fetch('/api/live?'+seq+','+last,{headers,signal:AbortSignal.timeout(5000)})
  if(!res.ok)throw Error()
  show(await res.json())
 }catch(e){online=false;document.body.classList.add('lost');$('state').className='error';$('state').textContent='连接中断';$('connected').textContent='等待重新连接';buttons()}
 finally{waiting=false;timer=setTimeout(poll,['library','versions'].includes(tab)?10000:online?1000:4000)}
}
document.addEventListener('visibilitychange',()=>{if(!document.hidden){history=[];last=0;poll()}else clearTimeout(timer)})
$('refresh').onclick=()=>{poll();toast('已请求最新状态')}
$('copy').onclick=async()=>{try{await navigator.clipboard.writeText(data.address);toast('已复制 '+data.address)}catch{toast(data.address)}}
async function action(op,body=''){
 if(busy)return;busy=true;buttons()
 try{
  const r=await fetch('/api/'+op,{method:'POST',headers,body,signal:AbortSignal.timeout(8000)})
  if(!r.ok)throw Error(await r.text())
  if(op==='command'){$('cmd').value='';if(paused)pause(false)}
  else toast('操作已提交')
  await poll()
 }catch(e){toast(e.message)}finally{busy=false;buttons();if(op==='command')$('cmd').focus()}
}
const dialog=$('confirm')
function confirm(op){
 dialog.querySelector('h2').textContent=op==='restart'?'重启服务器？':'停止服务器？'
 dialog.querySelector('p').textContent='当前在线人数 '+$('people').textContent+'。服务器将断开玩家连接并保存世界。'+(op==='restart'?'正常退出后自动重新启动。':'')
 $('agree').onclick=()=>{dialog.close();action(op)};dialog.showModal()
}
$('cancel').onclick=()=>dialog.close()
$('power').onclick=()=>['off','error'].includes(data.state)?action('start'):confirm('stop')
$('restart').onclick=()=>confirm('restart')
const cmds=[];let index=0
$('command').onsubmit=e=>{e.preventDefault();const value=$('cmd').value.trim();if(!value)return;cmds.push(value);index=cmds.length;action('command',value)}
$('cmd').onkeydown=e=>{if(e.key==='ArrowUp'||e.key==='ArrowDown'){e.preventDefault();index=Math.max(0,Math.min(cmds.length,index+(e.key==='ArrowUp'?-1:1)));$('cmd').value=cmds[index]||''}}
go();poll()
