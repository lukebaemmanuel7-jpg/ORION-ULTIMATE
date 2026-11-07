/* ORION ULTIMATE 0.7.1 — Jarvis Command Center UI layer.
 * Default visual reference: command-center dashboard (reference image 2).
 * Alternate visual reference: holographic armored reactor (reference image 1).
 * Presentation only: never fabricates device or AI capabilities.
 */
(function () {
'use strict';
if (window.__orionCommandCenterLoaded) return;
window.__orionCommandCenterLoaded = true;
const style = document.createElement('style');
style.id = 'orion-command-center-style';
style.textContent = \`
:root{--cc-bg:#030b18;--cc-card:rgba(7,24,47,.94);--cc-border:rgba(55,165,220,.28);--cc-cyan:#35d9f5;--cc-muted:#89a9c2}
body{background-color:var(--cc-bg)!important;background-image:radial-gradient(ellipse at 53% 32%,rgba(0,164,220,.13),transparent 48%),linear-gradient(135deg,#020813,#06152a 55%,#020813)!important}
header{padding:10px 18px 4px!important;border-bottom:1px solid var(--cc-border);background:rgba(2,10,23,.86)}
.brand-title{letter-spacing:5px!important}.status-pill{border-radius:12px!important;background:rgba(5,22,42,.9)!important}
main.wrap{display:grid!important;grid-template-columns:minmax(190px,230px) minmax(360px,1fr) minmax(230px,270px)!important;grid-template-areas:"menu hero actions" "menu status status" "dock dock dock"!important;align-items:start;gap:14px!important;max-width:1800px;margin:0 auto;padding:14px 18px 18px!important}
.panel-menu{grid-area:menu!important;position:sticky;top:10px}.hero-zone{grid-area:hero!important;width:100%;min-width:0;align-self:stretch;justify-content:flex-start}.panel-actions{grid-area:actions!important}
.status-row{grid-area:status!important;display:grid!important;grid-template-columns:repeat(4,minmax(0,1fr))!important;gap:12px!important}.dock{grid-area:dock!important}
.panel{background:linear-gradient(160deg,rgba(9,30,56,.96),rgba(3,13,29,.97))!important;border:1px solid var(--cc-border)!important;border-radius:13px!important;box-shadow:0 8px 26px rgba(0,0,0,.22),inset 0 1px rgba(130,220,255,.05)!important}
.panel-title{color:#9bdff4!important;font-size:.92rem!important;letter-spacing:1.1px!important}.menu-list{gap:5px!important}
.menu-item{min-height:40px!important;padding:7px 10px!important;border:1px solid transparent!important;background:rgba(28,69,105,.25)!important;font-size:.98rem!important}
.menu-item.active{background:linear-gradient(90deg,rgba(0,184,229,.25),rgba(22,83,133,.22))!important;border-color:rgba(53,217,245,.5)!important;box-shadow:inset 3px 0 var(--cc-cyan)!important}
.hero{width:min(100%,720px)!important;aspect-ratio:1.65!important;max-height:390px;margin:auto}.hero>svg{opacity:.14;transition:opacity .25s ease}
.hero:before{content:"";position:absolute;width:min(54%,300px);aspect-ratio:1;left:50%;top:47%;transform:translate(-50%,-50%);border-radius:50%;border:1px solid rgba(68,216,255,.42);background:radial-gradient(circle,rgba(23,195,245,.22),rgba(7,41,80,.22) 48%,transparent 70%);box-shadow:0 0 55px rgba(0,181,255,.22),inset 0 0 38px rgba(0,181,255,.18)}
.hero:after{content:"";position:absolute;width:min(70%,390px);aspect-ratio:1;left:50%;top:47%;transform:translate(-50%,-50%) rotate(-18deg);border:1px solid rgba(53,217,245,.25);border-radius:50%;box-shadow:0 0 0 20px rgba(40,160,210,.025),0 0 0 42px rgba(40,160,210,.02)}
.reactor-pos{top:47.5%!important;width:25%!important;z-index:2}.arc-reactor{background:radial-gradient(circle,#0d4169,#031326 72%)!important}
.message-banner{margin-top:-8px!important;border-radius:12px!important;width:100%!important;background:rgba(4,20,39,.94)!important}.ask-form{width:100%!important}
.ask-form input,.ask-form button{border-radius:10px!important}.action-card{border-radius:10px!important;padding:10px!important;background:rgba(18,57,91,.3)!important}
.action-icon{width:36px!important;height:36px!important;font-size:1.5rem!important}.cc-extra{min-height:150px}
.cc-agent-grid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px}.cc-agent{border:1px solid rgba(67,174,213,.2);border-radius:9px;padding:9px;background:rgba(10,36,61,.65);min-width:0}
.cc-agent b{display:block;font-size:.92rem;color:#d8f4ff}.cc-agent small{color:var(--cc-muted);font-size:.78rem}
.cc-status{display:inline-flex;align-items:center;gap:6px;color:#8caec5;font-size:.76rem}.cc-status:before{content:"";width:7px;height:7px;border-radius:50%;background:#e5b65a;display:inline-block}
.cc-status.ready:before{background:#36db9b;box-shadow:0 0 8px #36db9b}.cc-feed{display:flex;flex-direction:column;gap:8px}
.cc-feed-row{display:flex;align-items:flex-start;gap:8px;color:#c9dbea;font-size:.86rem}.cc-feed-row:before{content:"";width:7px;height:7px;margin-top:5px;border-radius:50%;background:#35d9f5;flex:none}
.cc-theme-switch{border:1px solid var(--cc-border);border-radius:9px;padding:8px 10px;color:#9feeff;background:#071a30;font-size:.82rem;font-weight:700}
body.orion-armor-theme .hero{aspect-ratio:600/520!important;max-height:none}body.orion-armor-theme .hero>svg{opacity:1}
body.orion-armor-theme .hero:before,body.orion-armor-theme .hero:after{opacity:0}
body.orion-armor-theme .reactor-pos{top:75.4%!important;width:21.6%!important}
body.orion-armor-theme .message-banner{margin-top:clamp(-48px,-8vw,-26px)!important}
@media(max-width:1050px){main.wrap{grid-template-columns:minmax(160px,210px) minmax(0,1fr)!important;grid-template-areas:"menu hero" "actions actions" "status status" "dock dock"!important}.status-row{grid-template-columns:repeat(2,minmax(0,1fr))!important}}
@media(max-width:680px){main.wrap{display:flex!important;flex-direction:column!important;padding:10px!important}.panel-menu{position:static;width:100%}.hero-zone,.panel-actions,.status-row,.dock{width:100%}.status-row{display:grid!important;grid-template-columns:1fr!important}.hero{aspect-ratio:1.45!important}.cc-agent-grid{grid-template-columns:1fr 1fr}.datetime .clock{font-size:1.45rem!important}}
\`;
document.head.appendChild(style);
function init(){
const actions=document.querySelector('.header-actions');
if(actions&&!document.getElementById('cc-theme-switch')){
const b=document.createElement('button');b.id='cc-theme-switch';b.className='cc-theme-switch';b.type='button';b.textContent='Interface : Jarvis';
b.title='Basculer entre le centre de commandement et le réacteur holographique';
b.addEventListener('click',function(){const armor=document.body.classList.toggle('orion-armor-theme');b.textContent=armor?'Interface : Réacteur':'Interface : Jarvis';try{localStorage.setItem('orion-ui-theme',armor?'armor':'jarvis')}catch(e){}});
actions.prepend(b);let saved='jarvis';try{saved=localStorage.getItem('orion-ui-theme')||'jarvis'}catch(e){}
if(saved==='armor'){document.body.classList.add('orion-armor-theme');b.textContent='Interface : Réacteur'}
}
const row=document.querySelector('.status-row');
if(row&&!document.getElementById('cc-agents')){
const agents=document.createElement('section');agents.id='cc-agents';agents.className='panel cc-extra';
agents.innerHTML='<div class="panel-title">Agents ORION</div><div class="cc-agent-grid"><div class="cc-agent"><b>Raisonnement IA</b><span class="cc-status">Selon le modèle connecté</span></div><div class="cc-agent"><b>Mémoire</b><span class="cc-status ready">Stockage local</span></div><div class="cc-agent"><b>Agent système</b><span class="cc-status">Outils Android limités</span></div><div class="cc-agent"><b>Recherche</b><span class="cc-status">Connecteur à configurer</span></div></div>';
const feed=document.createElement('section');feed.id='cc-feed';feed.className='panel cc-extra';
feed.innerHTML='<div class="panel-title">Flux d’intelligence</div><div class="cc-feed"><div class="cc-feed-row">Compréhension du langage naturel via le modèle IA configuré.</div><div class="cc-feed-row">Mémoire conversationnelle enregistrée localement.</div><div class="cc-feed-row">Le pilotage des applications exige des connecteurs Android autorisés.</div><div class="cc-feed-row">Les actions sensibles restent soumises à confirmation.</div></div>';
row.appendChild(agents);row.appendChild(feed);
}
const list=document.querySelector('.menu-list');
if(list&&!document.getElementById('cc-apps-menu')){
[['Agents IA','Les agents affichés indiquent leur état réel d’intégration.'],['Applications','Le pilotage des applications sera fourni par des connecteurs Android explicites.'],['Automatisations','Les opérations automatisées respecteront les permissions et confirmations.']].forEach(function(x,i){
const b=document.createElement('button');b.className='menu-item';b.id=i===1?'cc-apps-menu':'cc-extra-menu-'+i;b.type='button';b.innerHTML='<span><strong>◇</strong>'+x[0]+'</span><span>›</span>';
b.addEventListener('click',function(){const t=document.getElementById('orion-response-text');if(t)t.textContent=x[1]});list.appendChild(b);
});
}
const v=document.querySelector('.core-text p');if(v)v.textContent='ULTIMATE 0.7.1';
const sub=document.querySelector('.brand-subtitle');if(sub)sub.textContent='Personal AI Command Center';
}
if(document.readyState==='loading')document.addEventListener('DOMContentLoaded',init,{once:true});else init();
})();