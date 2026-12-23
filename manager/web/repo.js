(()=>{
const root=$('repo'),dlg=document.createElement('dialog');dlg.id='editor';document.body.append(dlg)
let sum,files={},selected='',working=false,search='',kind='mods',side='both',source='',limit=70
const esc=x=>String(x??'').replaceAll('&','&amp;').replaceAll('<','&lt;').replaceAll('>','&gt;').replaceAll('"','&quot;').replaceAll("'","&#39;")
const fmt=n=>n>=1048576?(n/1048576).toFixed(2)+' MiB':n>=1024?(n/1024).toFixed(1)+' KiB':n+' B'
const labels={client:'客户端',server:'服务端',both:'双端'}
const opts=(obj,value)=>Object.entries(obj).map(([v,s])=>'<option value="'+esc(v)+'" '+(value===v?'selected':'')+'>'+esc(s)+'</option>').join('')
const versions=(v,includeEmpty=false)=>opts(Object.fromEntries([...(includeEmpty?[['','空白版本']]:[]),...sum.versions.map(x=>[x.version,x.version])]),v)
const button=(id,title,c='')=>'<button id="'+id+'" class="'+c+'">'+title+'</button>'
const stats=arr=>'<div class="summary">'+arr.map(([name,v,i])=>'<div class="box"><i>'+icon(i)+'</i>'+esc(name)+'<b>'+esc(v)+'</b></div>').join('')+'</div>'
const uri=(op,q)=>'/repo/'+op+'?'+new URLSearchParams(q)
async function api(op,q={},body){
 let r=await fetch(uri(op,q),{headers,method:body===undefined?'GET':'POST',body})
 if(!r.ok)throw Error((await r.text()).slice(0,220));return r.json()
}
function modal(title,html,act,fn){
 dlg.innerHTML='<h2>'+esc(title)+'</h2>'+html+'<div class="actions">'+button('back','取消')+button('doit',act,'primary')+'</div>'
 $('back').onclick=()=>dlg.close()
 $('doit').onclick=()=>{let cb=fn();if(cb===false)return;dlg.close()}
 dlg.showModal()
}
function message(t){root.innerHTML='<div class="box pad"><div class="progress">'+esc(t)+'</div></div>'}
async function mutate(op,q={},body='',after){
 if(working)return
 working=true;message('正在处理…')
 let handle=setInterval(async()=>{try{let j=await api('job');if(j.busy&&working)message(j.progress||'正在处理…')}catch{}},900)
 try{
  let r=await api(op,q,body);toast(r.result)
  if(after)after()
 }catch(e){toast(e.message)}
 finally{working=false;clearInterval(handle);load()}
}
function draftFrom(v){
 const start=()=>mutate('create',{from:v},'',()=>{selected='@'})
 if(sum.draft)modal('替换已有草稿？','<p>现有草稿会被替换，已发布版本不受影响。</p>','替换草稿',start)
 else start()
}
function diffHtml(d){
 let parts=[['add','新增','mint'],['change','替换','gold'],['remove','删除','red']]
 return '<div class="line">'+parts.map(([k,l,c])=>'<b class="'+c+'">'+l+' '+Object.keys(d[k]).length+'</b>').join('　')+'<span class="grow"></span>下载 '+fmt(d.bytes)+'</div><div class="change">'+parts.map(([k,l,c])=>Object.entries(d[k]).map(([n,a])=>'<div><span class="'+c+'">'+l+'</span>　'+esc(n)+(a.bytes?'　'+fmt(a.bytes):'')+'</div>').join('')).join('')+'</div>'
}
async function renderVersions(){
 let items=sum.versions
 root.innerHTML=stats([['正式版本',sum.stable||'未发布','versions'],['测试版本',sum.beta||'未发布','terminal'],['历史版本',items.length+' 个','library']])+
 '<section class="box"><div class="bar"><h3>'+(sum.draft?'发布草稿':'新建版本')+'</h3>'+(sum.draft?button('edit','管理草稿资源')+button('discard','放弃草稿'):button('create','从当前版本新建'))+'</div><div class="pad"><div class="line"><select id="mode">'+opts({patch:'增量 ZIP',full:'完整 ZIP'},items.length?'patch':'full')+'</select><span>基于</span><select id="base">'+(sum.draft?'<option value="@">当前草稿</option>':'')+versions(sum.draft?'@':sum.stable,true)+'</select><span class="grow"></span><span class="note">最大 2 GiB</span></div><input hidden id="zip" type="file" accept=".zip"><div role="button" tabindex="0" class="drop" id="drop"><b class="gold">选择压缩包或拖到这里</b><p id="hint"></p></div><div id="draftView"></div></div></section>'+
 '<section class="box"><div class="bar"><h3>发布记录</h3><em>切换版本仅更新分发指向，不改动正在使用的存档。</em></div><div class="gridtable"><table><thead><tr><th>版本 / 更新说明</th><th>文件数</th><th>入库时间</th><th>操作</th></tr></thead><tbody>'+items.map((r,i)=>'<tr><td><b>'+esc(r.version)+'</b>'+(sum.stable===r.version?'<span class="tag green">正式</span>':'')+(sum.beta===r.version?'<span class="tag">测试</span>':'')+'<span class="desc">'+esc(r.notes)+'</span></td><td>'+r.count+'</td><td>'+new Date(r.time).toLocaleString('zh-CN',{hour12:false})+'</td><td><div class="line"><button class="link" data-action="copy" data-id="'+i+'">克隆</button><button class="link" data-action="switch" data-id="'+i+'">切换</button></div></td></tr>').join('')+'</tbody></table></div></section>'+
 (items.length?'<section class="box"><div class="bar"><h3>跨版本增量包</h3><a href="'+uri('manifest',{v:sum.stable||items[0].version})+'" download="manifest.json">下载当前客户端清单</a></div><div class="pad"><div class="line"><select id="from">'+versions(items.at(-1).version,true)+'</select> → <select id="to">'+versions(sum.stable||items[0].version)+'</select><select id="deltaSide">'+opts({client:'客户端',server:'服务端共享资源',both:'全部资源'},'client')+'</select><span class="grow"></span><a id="download">下载 ZIP ↓</a></div><p class="note">清单包含旧文件校验值。普通解压不会执行删除，下载后请核对 delete.txt。</p><div id="diff"></div></div></section>':'')
 $('mode').onchange=()=>{$('hint').textContent=$('mode').value==='full'?'以新包为准，缺失项列为删除。请上传含完整模组的客户端。':'保留未变动文件。同 ID 模组自动替换，额外删除项写入根目录 delete.txt，每行一个相对路径。'};$('mode').onchange()
 function upload(file){
  if(!file)return
  let q={mode:$('mode').value,base:$('base').value}
  modal('导入到草稿','<p>'+esc(file.name)+' · '+fmt(file.size)+'</p><p>'+(q.mode==='full'?'完整导入会替换草稿全部资源。':'根据所选基线创建草稿。')+'不会直接发布或修改游戏实例。</p>','确认导入',()=>mutate('upload',q,file,()=>selected='@'))
 }
 $('zip').onchange=()=>upload($('zip').files[0]);$('drop').onclick=()=>$('zip').click()
 $('drop').onkeydown=e=>{if(e.key==='Enter')$('zip').click()}
 $('drop').ondragover=e=>{e.preventDefault();$('drop').classList.add('hover')}
 $('drop').ondragleave=()=>$('drop').classList.remove('hover')
 $('drop').ondrop=e=>{e.preventDefault();$('drop').classList.remove('hover');upload(e.dataTransfer.files[0])}
 root.querySelectorAll('[data-action]').forEach(b=>b.onclick=()=>{
  const v=items[b.dataset.id].version
  if(b.dataset.action==='copy')return draftFrom(v)
  modal('切换发布版本','<p>将所选渠道指向 '+esc(v)+'。不会修改历史版本文件。</p><select id="chan">'+opts({stable:'正式',beta:'测试'},'stable')+'</select>','确认切换',()=>mutate('switch',{v,channel:$('chan').value}))
 })
 if(items.length){
  async function calc(){
   const q={from:$('from').value,v:$('to').value,side:$('deltaSide').value},el=$('diff')
   const link=$('download');link.removeAttribute('href')
   const stamp=el.dataset.key=JSON.stringify(q)
   try{let d=await api('diff',q);if(el.dataset.key===stamp){el.innerHTML=diffHtml(d);link.href=uri('patch',q);link.download='Riftmint-'+(q.from||'full')+'-to-'+q.v+'.zip'}}catch(e){toast(e.message)}
  }
  $('from').onchange=$('to').onchange=$('deltaSide').onchange=calc;calc()
 }
 if(!sum.draft){$('create').onclick=()=>draftFrom(sum.stable);return}
 $('discard').onclick=()=>modal('放弃当前草稿？','<p>仅移除草稿记录，历史版本保持不变。</p>','放弃',()=>mutate('discard'))
 $('edit').onclick=()=>{selected='@';location.hash='library'}
 let el=$('draftView'),d=await api('diff',{from:sum.base,v:'@',side:'both'})
 if(!el.isConnected)return
 el.innerHTML='<p class="note">相对 '+esc(sum.base||'空白版本')+' 的文件变更 · 两端合计</p>'+diffHtml(d)+'<div class="line"><input id="ver" class="grow" placeholder="新版本号，例如 0.39.12" maxlength="40"><select id="chanPublish">'+opts({stable:'正式渠道',beta:'测试渠道'},'beta')+'</select></div><textarea id="notes" rows="3" maxlength="3000" placeholder="更新说明"></textarea><div class="line"><span class="grow"></span>'+button('publish','确认发布','primary')+'</div>'
 $('publish').onclick=()=>{
  let v=$('ver').value.trim(),channel=$('chanPublish').value,notes=$('notes').value
  if(!/^[0-9][a-zA-Z0-9._-]{0,39}$/.test(v))return toast('请输入有效的新版本号')
  modal('发布 '+esc(v)+' 到'+(channel==='stable'?'正式':'测试')+'渠道？','<p>将生成不可覆盖的版本清单并立即切换此渠道。请确认资源来源和两端范围。</p>'+diffHtml(d),'发布',()=>mutate('publish',{v,channel},notes,()=>selected=v))
 }
}
async function library(){
 if(!selected||selected==='@'&&!sum.draft)selected=sum.draft?'@':sum.stable||sum.versions[0]?.version||''
 if(!selected){root.innerHTML='<div class="empty">请先到版本发布页导入客户端。</div>';return}
 files=(await api('files',{v:selected})).files
 if(tab!=='library')return
 let list=Object.entries(files),mods=list.filter(([k])=>k.startsWith('mods/')),matched=mods.filter(([,a])=>sum.cf[a.sha256]?.url).length
 let draft=selected==='@'
 root.innerHTML=stats([['资源总量',fmt(list.reduce((n,[,a])=>n+a.bytes,0)),'library'],['模组数量',mods.length+' 个','home'],['CF 可直接下载',matched+' / '+mods.length,'versions']])+
 '<div class="box"><div class="bar"><h3>文件管理</h3><select id="verSelect">'+(sum.draft?'<option value="@">发布草稿</option>':'')+versions(selected)+'</select>'+button('match',sum.key?'CF 自动匹配':'配置 CF 匹配')+(draft?button('single','添加文件','primary'):button('clone','创建草稿','primary'))+'</div><div class="pad"><div class="line"><input id="query" placeholder="搜索文件名、Mod ID 或 CF 项目 ID"><select id="kind">'+opts({all:'全部文件',mods:'模组',config:'配置',kubejs:'KubeJS',resourcepacks:'资源包',shaderpacks:'光影'},kind)+'</select><select id="side">'+opts({both:'全部范围',client:'客户端可用',server:'服务端可用'},side)+'</select><select id="source">'+opts({'':'全部来源',cf:'CF 直连',blocked:'CF 无下载地址',local:'本地资源',pending:'未匹配模组'},source)+'</select></div><div class="note" id="matches"></div></div><div class="gridtable"><table><thead><tr><th>资源 / 标识</th><th>大小</th><th>范围</th><th>来源</th><th>管理</th></tr></thead><tbody id="rows"></tbody></table><div id="more" class="line pad"></div></div><details><summary>匹配与分发规则</summary><p>CF 精确匹配需指纹、字节数和 SHA-1 一致。仅有已授权下载链接的文件使用 CF 直连。其余文件保留在私有本地库，上公网前需核对分发许可。新文件默认仅客户端，已知公共文件沿用原有清单。服务端范围不包含完整运行库。</p></details></div>'
 $('verSelect').value=selected;$('verSelect').onchange=e=>{selected=e.target.value;load()}
 if(!draft)$('clone').onclick=()=>draftFrom(selected)
 else $('single').onclick=()=>modal('添加或替换文件','<input id="pick" type="file"><label>安装相对路径</label><input id="filename" placeholder="留空则按 mods/文件名 导入"><label>安装范围</label><select id="target">'+opts(labels,'client')+'</select><p>同 Mod ID 的旧文件会替换，并继承旧文件的范围。可在草稿中再次修改。</p>','添加',()=>{
  let f=$('pick').files[0];if(!f)return false
  return mutate('upload',{mode:'single',name:$('filename').value.trim()||'mods/'+f.name,base:'@',side:$('target').value},f)
 })
 $('match').onclick=()=>{
  modal('CurseForge 自动匹配','<p>只向 CF 发送未匹配模组的文件指纹。密钥仅在管理器进程中使用，不写入清单。也可在启动前配置 CURSEFORGE_API_KEY。</p><label>API Key</label><input type="password" autocomplete="off" id="cfKey" placeholder="'+(sum.key?'已有密钥，留空继续使用':'输入 CurseForge API Key')+'"><p><a href="https://forms.monday.com/forms/dce5ccb7afda9a1c21dab1a1aa1d84eb?r=use1" target="_blank" rel="noreferrer">申请第三方 API Key ↗</a></p>'+(sum.key?button('forget','清除临时密钥'):''),'开始匹配',()=>{const k=$('cfKey').value.trim();if(!k&&!sum.key)return false;$('cfKey').value='';return mutate('match',{v:selected},k)})
  if($('forget'))$('forget').onclick=()=>{dlg.close();mutate('forget')}
 }
 function origin(k,a){
  let m=sum.cf[a.sha256]
  return m?m.url?'cf':'blocked':k.startsWith('mods/')&&a.modId!=='rift'?'pending':'local'
 }
 function display(){
  let found=list.filter(([k,a])=>(kind==='all'||k.startsWith(kind+'/'))&&(side==='both'||a.side==='both'||side===a.side)&&(!source||origin(k,a)===source)&&(k+' '+a.modId+' '+(sum.cf[a.sha256]?.project||'')).toLowerCase().includes(search.toLowerCase()))
  $('matches').textContent='共 '+found.length+' 个文件 · '+(draft?'草稿修改不会影响现有版本':'历史版本只读，克隆后可编辑')+' · '+(sum.key?'已启用导入时匹配':'CF 未配置')
  $('rows').innerHTML=found.slice(0,limit).map(([k,a],i)=>{
   let src=origin(k,a),m=sum.cf[a.sha256]
   return '<tr><td>'+esc(k.split('/').pop())+'<span class="desc">'+esc(a.modId||k.slice(0,k.lastIndexOf('/')))+' · '+(a.core?'核心':'可选')+'</span></td><td>'+fmt(a.bytes)+'</td><td>'+labels[a.side]+'</td><td class="'+(src==='cf'?'mint':src==='pending'?'gold':'')+'">'+({local:'本地',pending:'待匹配',cf:'CF',blocked:'CF 受限'})[src]+(m?' #'+m.project:'')+'</td><td><button data-r="'+i+'" class="link">'+(draft?'编辑':'详情')+'</button></td></tr>'
  }).join('')
  $('more').innerHTML=found.length>limit?button('nextBatch','继续显示'):''
  if($('nextBatch'))$('nextBatch').onclick=()=>{limit+=70;display()}
  $('rows').onclick=e=>{
   const i=e.target.closest('[data-r]')?.dataset.r;if(i===undefined)return
   let [name,a]=found[i],m=sum.cf[a.sha256]
   modal('资源详情','<p style="overflow-wrap:anywhere">'+esc(name)+'<br>SHA-256<br>'+a.sha256+'<br>'+(a.sha1?'CF 指纹 '+a.fingerprint:'')+(m?'<br>项目 ID '+m.project+' · 文件 ID '+m.file:'')+'</p>'+(draft?'<label>安装范围</label><select id="target">'+opts(labels,a.side)+'</select><label><input id="core" type="checkbox" '+(a.core?'checked':'')+'> 核心文件</label>'+button('removeItem','从草稿移除'):'<p>此文件已归档</p>'),draft?'保存':'关闭',()=>{if(draft)mutate('edit',{name,side:$('target').value,core:$('core').checked})})
   if(draft)$('removeItem').onclick=()=>{dlg.close();modal('从草稿移除？','<p style="overflow-wrap:anywhere">'+esc(name)+'</p>','移除',()=>mutate('edit',{name,remove:true}))}
  }
 }
 $('query').value=search
 for(const k of ['query','kind','side','source'])$(k).oninput=()=>{
  search=$('query').value;kind=$('kind').value;side=$('side').value;source=$('source').value;limit=70;display()
 }
 display()
}
async function load(){
 if(!['versions','library'].includes(tab)||working)return
 try{sum=await api('summary');if(tab==='versions')await renderVersions();if(tab==='library')await library()}catch(e){message(e.message)}
}
window.repoLoad=load;load()
})()
