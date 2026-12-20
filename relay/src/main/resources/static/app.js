const h=React.createElement, state=React.useState;
const examples=['Build a URL shortener','Expire new links after 7 days','Make links more secure','Allow only example.org'];
function Console(){
 const [key,auth]=state('');
 const [spec,edit]=state(examples[0]),[run,set]=state({}),[msg,say]=state(''),[url,type]=state('https://example.org'),[link,show]=state({}),[count,stats]=state(null);
 async function request(path,data,done){
  say('Working…');
  try{
   const response=await fetch(path,{method:data?'POST':'GET',headers:{'Content-Type':'application/json',...(key?{Authorization:'Bearer '+key}:{})},body:JSON.stringify(data)});
   if(!response.ok)throw Error(response.status+' • '+(await response.text()).slice(0,180));
   done(await response.json()); say('');
  }catch(e){say(e.message)}
 }
 function update(r){if(r.replacement){request("/runs/"+r.replacement,null,update);return}set(r);localStorage.setItem('recent',r.id)}
 React.useEffect(()=>{const id=localStorage.getItem('recent');if(id)request('/runs/'+id,null,r=>{update(r);edit(r.spec)})},[]);
 const button=(label,fn,primary=false)=>h('button',{key:label,onClick:fn,className:primary?'primary':''},label);
 const stage=run.state, path='/runs/'+run.id;
 const action=(label,name)=>button(label,()=>request(path+'/'+name,{},update),name!=='reject');
 return h(React.Fragment,null,h('small',null,'ENGINEERING WORKSPACE'),h('h1',null,'Link policy review'),
 h('details',null,h('summary',null,'Access & reliability'),h('input',{type:'password',placeholder:'Optional role key',value:key,onChange:e=>auth(e.target.value)}),button('Load latest',()=>request('/runs/'+localStorage.getItem('recent'),null,update)),button('Show metrics',()=>request('/metrics',null,r=>say(JSON.stringify(r))))),
 h('output',{role:'status'},msg),
 h('div',{className:'grid'},h('div',null,
 h('section',null,h('h2',null,'01   /   Define the change'),
 ['Greenfield','Brownfield','Ambiguous','Restrict host'].map((x,i)=>button(x,()=>edit(examples[i]))),
 h('textarea',{'aria-label':'Requirement',value:spec,onChange:e=>edit(e.target.value)}),
 button('Create plan',()=>request('/runs',{spec},update),true),
 ['CLARIFY','DESIGN','REVIEW','STOPPED'].includes(stage)&&button('Revise this run',()=>request('/runs',{spec,parent:run.id},update))),
 h('section',null,h('h2',null,'02   /   Review & approve'),h('mark',null,stage||'Awaiting a request'),
 h('pre',null,run.spec),h('pre',null,run.plan),
 stage==='DESIGN'&&action('Approve & test','approve'),stage==='REVIEW'&&action('Release policy','release'),
 stage==='RELEASED'&&action('Roll back','rollback'),
 ['DESIGN','CLARIFY','REVIEW'].includes(stage)&&action('Reject','reject'),
 ['impact','diff','proof','previous','LinkRules.java','Check.java','README.md'].map(k=>run[k]&&h('details',{key:k,open:k==='LinkRules.java'},h('summary',null,k),h('pre',null,run[k]))))),
 h('div',null,h('section',null,h('h2',null,'Try a redirect'),h('input',{'aria-label':'HTTPS destination',value:url,onChange:e=>type(e.target.value)}),
 button('Shorten URL',()=>request('/links',{url},r=>{show(r);stats(null)}),true),
 link.path&&h('div',null,h('p',null,h('a',{href:link.path,target:'_blank',rel:'noreferrer'},link.path)),h('p',null,link.days?link.days+' days':'No expiry'),
 button('Refresh clicks',()=>request('/links/'+link.code+'/stats',null,r=>stats(r.clicks))),count)),
 h('section',null,h('h2',null,'Decision history'),h('pre',null,run.history||'No events yet.'),h('pre',null,run.id)))));
}
ReactDOM.createRoot(document.getElementById('app')).render(h(Console));
