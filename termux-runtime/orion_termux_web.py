"""Loopback-only responsive ORION JARVIS web console for Termux.

The dashboard exposes chat/history, memory integrity and recovery, explicit skill
permissions, manual allowlisted automations, bounded selected-file import, voice
controls and local translation. It never exposes arbitrary filesystem paths,
shell execution, sync administration or network proxies.
"""
from __future__ import annotations

import json
import secrets
import shutil
import subprocess
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit
import webbrowser
from orion_bridge_auth import OrionBridgeAuthenticator


MAX_BODY = 32 * 1024
MAX_CONTROL_BODY = 8 * 1024
MAX_TRANSLATION_BODY = 40 * 1024
MAX_MESSAGE = 8_000
MAX_CONCURRENT_REQUESTS = 12
MAX_REQUEST_DRAIN_SECONDS = 8.0

_PAGE = r"""<!doctype html>
<html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<meta name="theme-color" content="#050b16"><title>ORION — JARVIS</title>
<style>
:root{color-scheme:dark;--bg:#050b16;--panel:#0b1728;--line:#173958;--blue:#32baff;--cyan:#8be7ff;--muted:#91a9bc}
*{box-sizing:border-box}body{margin:0;background:radial-gradient(ellipse at 50% 12%,#10304b 0,#071322 38%,var(--bg) 75%);color:#eaf8ff;font:15px system-ui,sans-serif;min-height:100vh}
header{height:64px;border-bottom:1px solid var(--line);display:flex;align-items:center;justify-content:space-between;padding:0 18px;background:#06101ddd;position:sticky;top:0;backdrop-filter:blur(12px)}
.brand{letter-spacing:.2em;color:var(--cyan);font-weight:800}.pill{font-size:12px;color:#a8f2cf;border:1px solid #24634f;border-radius:30px;padding:6px 10px}
main{max-width:920px;margin:auto;padding:20px 14px 110px}.hero{text-align:center;padding:22px 0 16px}.orb{width:142px;height:142px;margin:0 auto 15px;border-radius:50%;border:1px solid #35baff99;box-shadow:0 0 26px #19a9ff55,inset 0 0 30px #1687d944;display:grid;place-items:center;position:relative;background:radial-gradient(circle,#1d6385 0,#10304d 42%,#071421 72%)}
.orb:before,.orb:after{content:"";position:absolute;inset:-9px;border:1px solid #32baff66;border-radius:50%;transform:rotateX(65deg)}.orb:after{inset:-18px;transform:rotateY(65deg)}.core{font-size:30px;color:white;text-shadow:0 0 16px var(--blue);letter-spacing:.08em}
h1{font-size:22px;letter-spacing:.22em;margin:4px}.tag{color:var(--muted);font-size:12px;letter-spacing:.13em}
.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:9px;margin:18px 0}.card{background:#0a1929cc;border:1px solid var(--line);border-radius:12px;padding:12px;min-width:0}.label{font-size:10px;color:var(--muted);letter-spacing:.12em;text-transform:uppercase}.value{margin-top:6px;font-weight:650;overflow-wrap:anywhere}.voice-actions{display:flex;flex-wrap:wrap;gap:5px;margin-top:8px}.voice-actions button{font-size:10px;padding:7px 8px}.translator{margin-top:14px}.translation-actions{display:flex;gap:8px;margin-top:8px}.translation-actions button{padding:9px 12px}.translation-result{white-space:pre-wrap;overflow-wrap:anywhere;margin-top:10px;color:var(--cyan)}.skills{margin:14px 0;border:1px solid var(--line);border-radius:14px;background:#081525dd;padding:13px}.skillhead{color:var(--cyan);font-size:12px;letter-spacing:.13em;margin-bottom:10px}.skillgrid{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:8px}.skillrow{border:1px solid #173958;border-radius:10px;padding:10px;min-width:0}.skillname{font-size:13px;font-weight:700}.skillmeta{font-size:10px;color:var(--muted);margin:4px 0 8px}.skillbuttons{display:flex;gap:5px;flex-wrap:wrap}.skillbuttons button{font-size:10px;padding:7px 8px}.documents{margin:14px 0;border:1px solid var(--line);border-radius:14px;background:#081525dd;padding:13px}.doccontrols{display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin:8px 0}.doccontrols input[type=file]{max-width:100%;font-size:12px}.docmeta{color:var(--muted);font-size:11px}.docchunk{display:flex;gap:8px;padding:8px;border-top:1px solid #173958;font-size:12px}.docchunk input{flex:0 0 auto}.docchunk span{white-space:pre-wrap;overflow-wrap:anywhere}.docstatus{font-size:12px;color:var(--cyan);margin:8px 0}@media(max-width:560px){.skillgrid{grid-template-columns:1fr}}
.chat{border:1px solid var(--line);border-radius:16px;background:#081525dd;overflow:hidden}.chathead{padding:13px 15px;border-bottom:1px solid var(--line);color:var(--cyan);letter-spacing:.12em;font-size:12px}.messages{height:min(48vh,460px);min-height:230px;overflow:auto;padding:14px;display:flex;flex-direction:column;gap:12px}.bubble{max-width:88%;white-space:pre-wrap;overflow-wrap:anywhere;padding:11px 13px;border-radius:13px;line-height:1.45}.orion{align-self:flex-start;background:#10273b;border:1px solid #1d5274}.user{align-self:flex-end;background:#123c59;border:1px solid #2679a6}.composer{display:flex;gap:8px;padding:12px;border-top:1px solid var(--line)}textarea{flex:1;resize:vertical;min-height:46px;max-height:130px;background:#06101d;border:1px solid #1b4564;border-radius:10px;padding:12px;color:white;font:inherit}button{background:linear-gradient(135deg,#167cb4,#15517c);border:1px solid #39baff;border-radius:10px;color:white;padding:0 17px;font-weight:700}button:disabled{opacity:.5}.foot{text-align:center;color:#718ba1;font-size:11px;padding:18px}
@media(max-width:560px){.grid{grid-template-columns:1fr 1fr}.orb{width:120px;height:120px}.messages{height:48vh}.composer{position:sticky;bottom:0;background:#081525}}
</style></head><body>
<header><div class="brand">O.R.I.O.N.</div><div class="pill" id="health">INITIALISATION…</div></header>
<main><section class="hero"><div class="orb"><div class="core">ORION</div></div><h1 id="runtime-title">INITIALISATION</h1><div class="tag">COMPRENDRE · ANTICIPER · ANALYSER · AGIR</div></section>
<section class="grid"><div class="card"><div class="label">Moteur local</div><div class="value" id="model">—</div></div><div class="card"><div class="label">Mémoire</div><div class="value" id="memory">—</div></div><div class="card"><div class="label">Voix</div><div class="value" id="voice">MICRO DÉSACTIVÉ</div><div class="voice-actions"><button type="button" id="voice-toggle">ACTIVER MICRO</button><button type="button" id="voice-listen">ÉCOUTER</button><button type="button" id="voice-speak">LIRE RÉPONSE</button><select id="voice-agent" aria-label="Profil vocal"><option value="orion">Voix ORION</option><option value="core-01">CORE-01</option><option value="mind-01">MIND-01</option><option value="mission-01">MISSION-01</option><option value="sentinel-01">SENTINEL-01</option><option value="nexus-01">NEXUS-01</option><option value="federation-01">FEDERATION-01</option><option value="connect-01">CONNECT-01</option><option value="android-01">ANDROID-01</option><option value="infra-01">INFRA-01</option><option value="qa-01">QA-01</option></select><select id="voice-language" aria-label="Langue vocale"><option value="fr">Français</option><option value="en">English</option></select></div></div></section>
<section class="skills"><div class="skillhead">COMPÉTENCES · AUTORISATIONS EXPLICITES</div><div class="skillgrid" id="skills"><div class="skillmeta">Chargement des compétences…</div></div></section>
<section class="skills"><div class="skillhead">MÉMOIRE · INTÉGRITÉ ET RÉCUPÉRATION</div><div class="doccontrols"><button type="button" id="memory-check">VÉRIFIER</button><button type="button" id="memory-recover">METTRE EN QUARANTAINE</button></div><div class="docstatus" id="memory-health">La mémoire est stockée dans data/.</div></section>
<section class="skills"><div class="skillhead">ROUTINES · EXÉCUTION MANUELLE UNIQUEMENT</div><div class="doccontrols"><select id="automation-skill"><option value="device.status">État appareil</option><option value="model.status">État moteur IA</option></select><input id="automation-interval" type="number" min="15" max="525600" value="60" aria-label="Intervalle en minutes"><button type="button" id="automation-create">CRÉER</button><button type="button" id="automation-run">EXÉCUTER LES ROUTINES DUES</button></div><div class="skillgrid" id="automations"><div class="skillmeta">Chargement des routines…</div></div><div class="docstatus" id="automation-result"></div><div class="docstatus">Les routines ne s’exécutent pas en arrière-plan. L’action « Exécuter » lance uniquement les routines arrivées à échéance.</div></section>
<section class="documents"><div class="skillhead">DOCUMENTS · IMPORT ET MÉMOIRE</div><div class="doccontrols"><input type="file" id="docfile" accept=".pdf,.txt,.md,.markdown,.html,.htm,.csv,.json,.docx,.odt"><label class="docmeta"><input type="checkbox" id="dococr"> Autoriser explicitement l’OCR PDF</label><button type="button" id="doc-import">IMPORTER</button></div><div class="docstatus" id="docstatus">Sélectionnez un fichier sur cet appareil.</div><div class="docmeta" id="doc-adapters-status">État des extracteurs PDF/OCR en attente du runtime.</div><div id="docchunks"></div><button type="button" id="doc-save" disabled>ENREGISTRER LES EXTRAITS CHOISIS</button></section>
 <section class="skills"><div class="skillhead">RECHERCHE COORDONNÉE · WEB + INDEX LOCAL + LIVRES HORS LIGNE</div><div class="doccontrols"><input id="research-query" maxlength="240" placeholder="Sujet à rechercher dans toutes les sources" style="flex:1;min-width:180px"><button type="button" id="research-search">RECHERCHER AVEC ORION</button></div><div class="docstatus" id="research-status">Le CORE consulte les sources disponibles sans enregistrer automatiquement les résultats.</div><div id="research-results" class="skillgrid"></div><div class="doccontrols"><button type="button" id="research-analyze">SYNTHÈSE + AUDIT CORE</button><button type="button" id="research-prepare">PRÉPARER UN DOSSIER</button></div><div class="docstatus" id="research-answer" aria-live="polite">La synthèse et le verrou de conclusion apparaîtront ici après analyse.</div><div class="docstatus" id="research-proposal">Aucun dossier préparé. La recherche et la prévisualisation ne modifient pas la bibliothèque.</div></section><section class="skills"><div class="skillhead">JOURNAL DES REVUES HUMAINES · KNOWLEDGE/RESEARCH</div><div class="doccontrols"><button type="button" id="review-log-refresh">ACTUALISER LE JOURNAL</button></div><div class="docstatus" id="review-log-status">Les décisions archivées sont consultables ici. Elles ne constituent pas des preuves scientifiques.</div><div id="review-log-list" class="skillgrid"></div><div class="doccontrols"><button type="button" id="review-log-export">EXPORTER LA SÉLECTION</button></div><div class="docstatus">Export limité aux décisions cochées. Le ZIP contient un manifeste et ses empreintes SHA-256; il n'est pas signé.</div><div id="review-log-detail" class="docstatus"></div></section><section class="skills"><div class="skillhead">BIBLIOTHÈQUE ORION · ACQUISITION ET LECTURE AUTONOME</div><div class="doccontrols"><input id="kiwix-query" maxlength="120" placeholder="Sujet à rechercher dans le catalogue"><button type="button" id="kiwix-search">EXPLORER LE CATALOGUE</button><button type="button" id="kiwix-auto">ORION SÉLECTIONNE ET ACQUIERT</button></div><div class="docstatus" id="kiwix-status">Sélection autonome autorisée dans la limite cumulative de 2 Gio. Téléchargements séquentiels et vérifiés.</div><div id="kiwix-results" class="skillgrid"></div><div class="doccontrols"><input id="kiwix-local-query" maxlength="160" placeholder="Rechercher dans les archives ORION"><button type="button" id="kiwix-local-search">RECHERCHER HORS LIGNE</button></div><div id="kiwix-local-results" class="skillgrid"></div><pre id="kiwix-article" class="docstatus" style="white-space:pre-wrap;overflow-wrap:anywhere;max-height:420px;overflow:auto"></pre></section>
<section class="chat"><div class="chathead">CONSOLE DE CONVERSATION</div><div class="messages" id="messages"><div class="bubble orion">Systèmes ORION initialisés. Je suis prêt à recevoir votre demande.</div></div><form class="composer" id="form"><textarea id="input" maxlength="8000" rows="1" placeholder="Écrivez votre message à ORION…" required></textarea><button id="send" type="submit">ENVOYER</button></form></section><section class="card translator"><div class="label">TRADUCTEUR HORS LIGNE FRANÇAIS ↔ ANGLAIS</div><textarea id="translation-input" maxlength="10000" rows="3" placeholder="Texte à traduire…"></textarea><div class="translation-actions"><button type="button" id="fr-en">FR → EN</button><button type="button" id="en-fr">EN → FR</button></div><div class="translation-result" id="translation-result">Le modèle Qwen local est utilisé en priorité. Le dictionnaire de secours est partiel.</div></section><div class="foot">Interface locale · Les messages sont traités par le runtime ORION de cet appareil.</div></main>
<script>
const orionBridgeToken=sessionStorage.getItem('orionBridgeToken')||prompt('Jeton privé de liaison ORION (Termux) :')||'';
if(orionBridgeToken)sessionStorage.setItem('orionBridgeToken',orionBridgeToken);
const orionNativeFetch=window.fetch.bind(window);
window.fetch=(input,init={})=>{const headers=new Headers(init.headers||{});headers.set('Authorization','Bearer '+orionBridgeToken);return orionNativeFetch(input,{...init,headers})};
const $=id=>document.getElementById(id), box=$('messages');let voiceEnabled=false,lastReply='',activeDocumentToken=null,kiwixEntries=[];
function bubble(text,kind){const d=document.createElement('div');d.className='bubble '+kind;d.textContent=text;box.appendChild(d);box.scrollTop=box.scrollHeight;return d}
async function status(){try{const r=await fetch('/api/status',{cache:'no-store'});if(!r.ok)throw Error();const s=await r.json();$('health').textContent=s.runtime==='ready'?'SYSTÈME EN LIGNE':(s.runtime==='degraded'?'SYSTÈME DÉGRADÉ':'ÉTAT INCONNU');$('runtime-title').textContent=s.runtime==='ready'?'ASSISTANT OPÉRATIONNEL':'FONCTIONNEMENT DÉGRADÉ';$('model').textContent=s.model_local?'QWEN LOCAL · OK':'MOTEUR INDISPONIBLE';$('memory').textContent=s.memory_health==='ok'?String(s.memory_records)+' éléments · '+String(s.reminders_active??0)+' rappels · '+String(s.reminders_due??0)+' à traiter':'MÉMOIRE INDISPONIBLE';const da=s.document_adapters||{};$('doc-adapters-status').textContent='PDF : '+(da.pdf_text_extraction||'inconnu')+' · OCR : '+(da.pdf_ocr||'inconnu')+' · OCR avec autorisation explicite · limite '+Math.round((da.max_input_bytes||0)/1048576)+' Mio';voiceEnabled=!!s.voice_microphone_enabled;$('voice').textContent=voiceEnabled?'MICRO AUTORISÉ':'MICRO DÉSACTIVÉ';$('voice-toggle').textContent=voiceEnabled?'DÉSACTIVER':'ACTIVER MICRO'}catch{$('health').textContent='API INDISPONIBLE'}}
$('form').addEventListener('submit',async e=>{e.preventDefault();const text=$('input').value.trim();if(!text)return;$('input').value='';bubble(text,'user');const pending=bubble('Analyse en cours…','orion');$('send').disabled=true;try{const r=await fetch('/api/chat',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({message:text})});const data=await r.json();if(!r.ok)throw Error(data.error||'Erreur de communication');pending.textContent=data.reply;lastReply=data.reply}catch{pending.textContent='Le service ORION est momentanément indisponible.'}finally{$('send').disabled=false;status()}});
async function voicePost(path,payload={}){const r=await fetch(path,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(payload)});const data=await r.json();if(!r.ok)throw Error(data.error||'Service vocal indisponible');return data}
$('voice-toggle').addEventListener('click',async()=>{try{const data=await voicePost('/api/voice/enable',{enabled:!voiceEnabled});voiceEnabled=data.enabled;$('voice').textContent=voiceEnabled?'MICRO AUTORISÉ':'MICRO DÉSACTIVÉ';$('voice-toggle').textContent=voiceEnabled?'DÉSACTIVER':'ACTIVER MICRO'}catch{$('voice').textContent='VOIX INDISPONIBLE'}});
$('voice-listen').addEventListener('click',async()=>{if(!voiceEnabled){$('voice').textContent='ACTIVEZ LE MICRO D’ABORD';return}try{$('voice').textContent='ÉCOUTE…';const data=await voicePost('/api/voice/listen');$('input').value=data.transcript||'';$('voice').textContent='TRANSCRIPTION PRÊTE'}catch{$('voice').textContent='RECONNAISSANCE INDISPONIBLE'}});
$('voice-speak').addEventListener('click',async()=>{if(!lastReply){$('voice').textContent='AUCUNE RÉPONSE À LIRE';return}try{await voicePost('/api/voice/speak',{text:lastReply,agent_id:$('voice-agent').value,language:$('voice-language').value});$('voice').textContent='LECTURE TERMINÉE'}catch{$('voice').textContent='SYNTHÈSE VOCALE INDISPONIBLE'}});
async function translateText(source,target){const text=$('translation-input').value.trim();if(!text){$('translation-result').textContent='Saisissez un texte à traduire.';return}const result=$('translation-result');result.textContent='Traduction en cours…';try{const r=await fetch('/api/translate',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({text,source,target})});const data=await r.json();if(!r.ok)throw Error(data.error||'Traduction indisponible');const warnings=(data.warnings||[]).join(' ');result.textContent=data.text+'\n\n'+data.quality+' · couverture '+Math.round(data.coverage*100)+'%'+(warnings?'\n'+warnings:'')}catch{result.textContent='Service de traduction indisponible.'}}
$('fr-en').addEventListener('click',()=>translateText('fr','en'));
$('en-fr').addEventListener('click',()=>translateText('en','fr'));
async function history(){try{const r=await fetch('/api/history?limit=50',{cache:'no-store'});if(!r.ok)return;const data=await r.json();if(!Array.isArray(data.messages)||!data.messages.length)return;box.innerHTML='';for(const item of data.messages){bubble(item.text,item.role==='user'?'user':'orion');if(item.role==='assistant')lastReply=item.text}}catch{}}
async function loadSkills(){try{const r=await fetch('/api/skills',{cache:'no-store'});if(!r.ok)return;const data=await r.json(),root=$('skills');root.replaceChildren();for(const skill of data.skills||[]){const row=document.createElement('div');row.className='skillrow';const name=document.createElement('div');name.className='skillname';name.textContent=skill.name;const meta=document.createElement('div');meta.className='skillmeta';meta.textContent=skill.id+' · '+skill.risk+' · '+(skill.registered?'ACTIVÉE':'DÉSACTIVÉE')+' · '+(skill.adapter_available?'ADAPTATEUR OK':'SANS ADAPTATEUR')+' · '+(skill.platform_available?'PLATEFORME OK':'PLATEFORME INDISPONIBLE');const actions=document.createElement('div');actions.className='skillbuttons';const grant=document.createElement('button');grant.textContent=skill.granted?'RÉVOQUER':'ACCORDER';grant.disabled=!skill.granted&&!skill.available;grant.addEventListener('click',()=>skillAction(skill.granted?'revoke':'grant',skill.id));const toggle=document.createElement('button');toggle.textContent=skill.enabled?'DÉSACTIVER':'ACTIVER';toggle.disabled=false;toggle.addEventListener('click',()=>skillAction(skill.enabled?'disable':'enable',skill.id));actions.append(grant,toggle);row.append(name,meta,actions);root.append(row)}}catch{$('skills').textContent='Compétences indisponibles.'}}
async function skillAction(action,id){try{const r=await fetch('/api/skills/'+action,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({skill_id:id,confirm:true})});const data=await r.json();if(!r.ok)throw Error(data.error||'Autorisation refusée');await loadSkills()}catch{$('skills').textContent='Modification refusée.'}}
async function checkMemory(){try{const r=await fetch('/api/memory/health',{cache:'no-store'});const data=await r.json();if(!r.ok)throw Error();$('memory-health').textContent=data.valid_records+' enregistrement(s) valide(s) · '+data.corrupt_records+' endommagé(s).'+((data.issues||[]).length?' Détails : '+data.issues.map(x=>x.domain+'/'+x.file+' ('+x.reason+')').join(', '):'')}catch{$('memory-health').textContent='Diagnostic mémoire indisponible.'}}
$('memory-check').addEventListener('click',checkMemory);
$('memory-recover').addEventListener('click',async()=>{if(!confirm('Mettre en quarantaine les enregistrements endommagés ? Les octets seront conservés hors de la mémoire active.'))return;try{const r=await fetch('/api/memory/recover',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({confirm:true})});const data=await r.json();if(!r.ok)throw Error();$('memory-health').textContent=(data.quarantined||[]).length+' fichier(s) mis en quarantaine · '+(data.skipped||[]).length+' non déplacé(s).';await checkMemory();status()}catch{$('memory-health').textContent='Récupération impossible; consultez les journaux Termux.'}});
async function loadAutomations(){try{const r=await fetch('/api/automations',{cache:'no-store'});const data=await r.json();if(!r.ok)throw Error();const root=$('automations');root.replaceChildren();for(const rule of data.rules||[]){const row=document.createElement('div');row.className='skillrow';const name=document.createElement('div');name.className='skillname';name.textContent=rule.skill_id+' · '+rule.interval_minutes+' min · '+(rule.enabled?'ACTIVE':'DÉSACTIVÉE');const meta=document.createElement('div');meta.className='skillmeta';meta.textContent=rule.id+' · '+(rule.last_result||'Jamais exécutée');const actions=document.createElement('div');actions.className='skillbuttons';for(const [action,label] of [[rule.enabled?'disable':'enable',rule.enabled?'DÉSACTIVER':'ACTIVER'],['delete','SUPPRIMER']]){const button=document.createElement('button');button.textContent=label;button.addEventListener('click',()=>automationAction(action,rule.id));actions.append(button)}row.append(name,meta,actions);root.append(row)}if(!(data.rules||[]).length)root.textContent='Aucune routine configurée.'}catch{$('automations').textContent='Automatisations indisponibles.'}}
async function automationAction(action,ruleId){try{const r=await fetch('/api/automations/'+action,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({rule_id:ruleId,confirm:true})});const data=await r.json();if(!r.ok)throw Error(data.error||'Action refusée');await loadAutomations()}catch{$('automations').textContent='Action de routine refusée.'}}
$('automation-create').addEventListener('click',async()=>{const interval=Number($('automation-interval').value);if(!Number.isInteger(interval)||interval<15||interval>525600){$('automations').textContent='Intervalle autorisé : 15 à 525600 minutes.';return}try{const r=await fetch('/api/automations/create',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({skill_id:$('automation-skill').value,interval_minutes:interval,confirm:true})});const data=await r.json();if(!r.ok)throw Error(data.error||'Création refusée');await loadAutomations()}catch{$('automations').textContent='Création de routine refusée.'}});
$('automation-run').addEventListener('click',async()=>{try{const r=await fetch('/api/automations/run',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({confirm:true})});const data=await r.json();if(!r.ok)throw Error();$('automation-result').textContent=(data.runs||[]).map(x=>x.id+' · '+x.status+' · '+x.message).join('\n')||'Aucune routine due.';await loadAutomations()}catch{$('automation-result').textContent='Exécution des routines indisponible.'}});
function createKiwixOpenButton(digest){
 const openButton=document.createElement('button');openButton.type='button';openButton.textContent='CONSULTER DANS ORION';
 openButton.addEventListener('click',async()=>{openButton.disabled=true;try{const opened=await fetch('/api/kiwix/open',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({sha256:digest,confirm:true})});const reader=await opened.json();if(!opened.ok)throw Error(reader.error||'Lecteur natif indisponible');$('kiwix-status').textContent='Archive prête · '+reader.article_count+' articles · lecture native ORION sans serveur Kiwix.';$('kiwix-local-query').focus()}catch(error){$('kiwix-status').textContent='Lecture locale indisponible : '+String(error.message||'erreur')}finally{openButton.disabled=false}});
 return openButton;
}
function researchCard(title,meta,body,url){
 const row=document.createElement('div');row.className='skillrow';
 const heading=document.createElement('div');heading.className='skillname';heading.textContent=String(title||'Source sans titre');
 const details=document.createElement('div');details.className='skillmeta';details.textContent=String(meta||'');
 const excerpt=document.createElement('div');excerpt.className='docstatus';excerpt.textContent=String(body||'');
 row.append(heading,details,excerpt);
 if(url){try{const parsed=new URL(url);if(parsed.protocol==='https:'||parsed.protocol==='http:'){const link=document.createElement('a');link.href=parsed.href;link.target='_blank';link.rel='noopener noreferrer';link.textContent='OUVRIR LA SOURCE';link.className='skillmeta';row.append(link)}}catch{}}
 return row;
}
async function searchResearchSources(){
 const query=$('research-query').value.trim(),root=$('research-results'),status=$('research-status');
 root.replaceChildren();
 if(query.length<2||query.length>240){status.textContent='Saisissez une recherche de 2 à 240 caractères.';return}
 status.textContent='CORE : consultation séquentielle des sources disponibles…';$('research-search').disabled=true;
 try{
  const response=await fetch('/api/research/search?q='+encodeURIComponent(query),{cache:'no-store'});
  const data=await response.json();if(!response.ok)throw Error(data.error||'Recherche indisponible');
  const sources=data.sources||{},web=sources.web||{},local=sources.local_index||{},offline=sources.offline_books||{};
  const groups=[
   ['WEB',web.results||[],item=>researchCard(item.title,(item.provider||'')+' · '+(item.source_tier||'origine Web')+(item.published_at?' · '+item.published_at:''),item.snippet,item.url)],
   ['INDEX LOCAL',local.results||[],item=>researchCard(item.subject,(item.domain||'')+' · '+(item.updated_at_ms?new Date(item.updated_at_ms).toLocaleString():'date inconnue')+' · '+(item.source||'provenance non indiquée'),item.content)],
   ['LIVRES HORS LIGNE',offline.results||[],item=>researchCard(item.title||item.path,(item.book_title||'Livre')+' · '+(item.path||''),item.snippet)]
  ];
  let total=0;
  for(const [label,items,render] of groups){
   const heading=document.createElement('div');heading.className='skillhead';heading.textContent=label+' · '+items.length;root.append(heading);
   for(const item of items.slice(0,10)){root.append(render(item));total++}
   if(!items.length){const empty=document.createElement('div');empty.className='docstatus';empty.textContent='Aucun résultat dans cette source.';root.append(empty)}
  }
  const conflicts=Array.isArray(data.potential_conflicts)?data.potential_conflicts:[];
  if(conflicts.length){
   const heading=document.createElement('div');heading.className='skillhead';
   heading.textContent='DÉSACCORDS À RELIRE DANS LEUR CONTEXTE · '+conflicts.length;root.append(heading);
   const contextLabels={different_context:'CONTEXTE EXPLICITEMENT DIFFÉRENT',possible_context_difference:'DIFFÉRENCE DE CONTEXTE POSSIBLE',same_context:'CONTEXTE PARTIELLEMENT ALIGNÉ',unclear:'CONTEXTE INSUFFISANT'};
   const dimensionLabels={period:'Période',population:'Population',geography:'Zone',scope:'Périmètre',unit:'Unité'};
   for(const conflict of conflicts.slice(0,10)){
    const card=document.createElement('div');card.className='skillrow';
    const title=document.createElement('div');title.className='skillname';
    title.textContent=(Array.isArray(conflict.signals)?conflict.signals:[]).join(' · ')||'Désaccord potentiel';
    const comparison=conflict.context_comparison||{};
    const summary=document.createElement('div');summary.className='skillmeta';
    summary.textContent=(contextLabels[comparison.status]||'CONTEXTE NON ÉVALUÉ')+' · '+String(comparison.reason||'Relecture des sources nécessaire.');
    card.append(title,summary);
    const dimensions=comparison.dimensions||{};
    for(const [key,label] of Object.entries(dimensionLabels)){
     const item=dimensions[key];if(!item)continue;
     const line=document.createElement('div');line.className='skillmeta';
     const left=Array.isArray(item.left)?item.left.join(', '):'non indiqué';
     const right=Array.isArray(item.right)?item.right.join(', '):'non indiqué';
     line.textContent=label+' · source A : '+(left||'non indiqué')+' · source B : '+(right||'non indiqué')+' · '+String(item.status||'inconnu');
     card.append(line);
    }
    const sourceLine=document.createElement('div');sourceLine.className='skillmeta';
    sourceLine.textContent=(Array.isArray(conflict.sources)?conflict.sources:[]).map(source=>String(source.label||'Source inconnue')).join(' ↔ ');
    card.append(sourceLine);root.append(card);
   }
  }
  const warnings=[web.warning,local.warning,offline.warning].filter(Boolean).map(String);
  const evidence=web.evidence;if(evidence&&Array.isArray(evidence.warnings))warnings.push(...evidence.warnings);
  status.textContent=total+' résultat(s) · '+(data.persisted===false?'aucun enregistrement effectué. ':'')+(warnings.length?'Précautions : '+warnings.slice(0,4).join(' · '):'Aucun avertissement signalé par les fournisseurs.');
 }catch(error){status.textContent='Recherche coordonnée indisponible : '+String(error.message||'erreur')}
 finally{$('research-search').disabled=false}
}
async function prepareResearchDossier(){
 const query=$('research-query').value.trim(),status=$('research-proposal');if(query.length<2||query.length>240){status.textContent='Saisissez d’abord un sujet de 2 à 240 caractères.';return}
 $('research-prepare').disabled=true;status.textContent='CORE : préparation d’un dossier Web, sans archivage…';
 try{const response=await fetch('/api/research/prepare',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({query})});const data=await response.json();if(!response.ok)throw Error(data.error||'Préparation impossible');status.replaceChildren();
 const summary=document.createElement('div');summary.className='docstatus';summary.textContent=data.message||('Dossier proposé pour '+data.target+' · '+(data.sources||[]).length+' source(s).');status.append(summary);
 if(!data.prepared){status.textContent=data.message||'Aucune proposition admissible.';return}
 const synthesis=document.createElement('pre');synthesis.className='docstatus';synthesis.style.whiteSpace='pre-wrap';synthesis.textContent=data.synthesis||'';status.append(synthesis);
 for(const source of(data.sources||[]))status.append(researchCard(source.title,source.provider+' · '+source.fingerprint,source.url,source.url));
 const actions=document.createElement('div');actions.className='doccontrols';const save=document.createElement('button');save.type='button';save.textContent='CONFIRMER L’ARCHIVAGE DANS KNOWLEDGE';const cancel=document.createElement('button');cancel.type='button';cancel.textContent='ANNULER';
 save.addEventListener('click',async()=>{if(!confirm('Archiver cette synthèse et les extraits Web listés dans KNOWLEDGE ? Aucun livre hors ligne ni contenu PRIVATE ne sera ajouté.'))return;save.disabled=true;cancel.disabled=true;try{const r=await fetch('/api/research/confirm',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({confirm:true})});const result=await r.json();if(!r.ok)throw Error(result.error||'Archivage refusé');status.replaceChildren();const done=document.createElement('div');done.className='docstatus';done.textContent=result.message||'Traitement terminé.';status.append(done)}catch(error){status.append(document.createTextNode(' · '+String(error.message||'erreur')));save.disabled=false;cancel.disabled=false}});
 cancel.addEventListener('click',async()=>{cancel.disabled=true;try{await fetch('/api/research/confirm',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({confirm:false})})}catch{}status.textContent='Proposition annulée. Aucun archivage effectué.'});actions.append(save,cancel);status.append(actions);
 }catch(error){status.textContent='Préparation indisponible : '+String(error.message||'erreur')}finally{$('research-prepare').disabled=false}}
async function synthesizeResearchAnswer(){
 const query=$('research-query').value.trim(),status=$('research-answer');
 if(query.length<2||query.length>240){status.textContent='Saisissez d’abord un sujet de 2 à 240 caractères.';return}
 const button=$('research-analyze');button.disabled=true;status.textContent='CORE : synthèse, vérification des affirmations et classement des risques…';
 try{
  const response=await fetch('/api/research/answer',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({query})});
  const data=await response.json();if(!response.ok)throw Error(data.error||'Analyse indisponible');
  status.replaceChildren();
  const review=data.risk_review||{},gate=String(review.conclusion_gate||'not_verified');
  const labels={blocked:'CONCLUSION BLOQUÉE · RISQUE CRITIQUE',manual_review_required:'REVUE HUMAINE REQUISE',not_verified:'AUDIT NON VÉRIFIÉ',clear_within_review_scope:'AUCUN RISQUE SUPÉRIEUR DÉTECTÉ DANS LE PÉRIMÈTRE EXAMINÉ'};
  const summary=document.createElement('div');summary.className='skillname';summary.textContent=labels[gate]||'STATUT DE REVUE INCONNU';status.append(summary);
  const counts=review.counts||{},meta=document.createElement('div');meta.className='skillmeta';
  meta.textContent='Risque maximal : '+String(review.highest_risk||'inconnu')+' · Critique : '+Number(counts.critical||0)+' · Élevé : '+Number(counts.high||0)+' · Modéré : '+Number(counts.moderate||0)+' · Faible : '+Number(counts.low||0)+' · Audit : '+String(data.review_status||'non vérifié');
  status.append(meta);
  const gateReasons=Array.isArray(review.gate_reasons)?review.gate_reasons:[];
  for(const reason of gateReasons.slice(0,8)){
   const row=document.createElement('div');row.className='skillrow';
   const title=document.createElement('div');title.className='skillname';title.textContent='MOTIF DU VERROU · '+String(reason.code||'signal');
   const detail=document.createElement('div');detail.className='skillmeta';
   detail.textContent=String(reason.detail||'Motif non détaillé')+
    (Array.isArray(reason.claim_ids)&&reason.claim_ids.length?' · Affirmations : '+reason.claim_ids.join(', '):'')+
    (Array.isArray(reason.paragraphs)&&reason.paragraphs.length?' · Paragraphes : '+reason.paragraphs.map(value=>'§'+String(value)).join(', '):'');
   row.append(title,detail);status.append(row);
  }
  const assessment=data.overall_assessment||{};
  if(assessment.status){
   const aggregate=document.createElement('div');aggregate.className='skillmeta';
   aggregate.textContent='Bilan CORE : '+String(assessment.status)+' · Conclusions terminales : '+
    (Array.isArray(assessment.terminal_claim_ids)?assessment.terminal_claim_ids.join(', '):'non disponibles')+
    ' · Paragraphes non couverts : '+
    (Array.isArray(assessment.unreviewed_paragraphs)&&assessment.unreviewed_paragraphs.length?assessment.unreviewed_paragraphs.map(value=>'§'+String(value)).join(', '):'aucun signalé');
   status.append(aggregate);
  }
  const coverage=assessment.coverage_audit||data.coverage_audit||{};
  const coverageLine=document.createElement('div');coverageLine.className='skillmeta';
  coverageLine.textContent='Couverture des paragraphes : '+Number(coverage.reviewed_paragraphs||0)+' / '+Number(coverage.statement_paragraphs||0)+' examinés · Non couverts : '+(Array.isArray(coverage.unreviewed_paragraphs)&&coverage.unreviewed_paragraphs.length?coverage.unreviewed_paragraphs.map(value=>'§'+String(value)).join(', '):'aucun signalé')+' · Sans référence : '+(Array.isArray(coverage.uncited_statement_paragraphs)&&coverage.uncited_statement_paragraphs.length?coverage.uncited_statement_paragraphs.map(value=>'§'+String(value)).join(', '):'aucun signalé');
  status.append(coverageLine);
  const composition=assessment.composition_audit||data.composition_audit||{};
  const compositionLine=document.createElement('div');compositionLine.className='skillmeta';
  const compositionItems=Array.isArray(composition.paragraphs_needing_split_review)?composition.paragraphs_needing_split_review:[];
  compositionLine.textContent='Propositions composées / implicites à revoir : '+(compositionItems.length?compositionItems.map(value=>'§'+String(value)).join(', '):'aucun signal non résolu')+' · Indices linguistiques : '+(Array.isArray(composition.paragraphs_with_composition_signals)?composition.paragraphs_with_composition_signals.length:0)+' paragraphe(s) · Détection heuristique';
  status.append(compositionLine);
  const note=document.createElement('div');note.className='docstatus';note.textContent='Classement déterministe non calibré. Il priorise la revue et ne certifie pas la vérité. Un état clair signifie seulement que les éléments couverts par cet audit borné ne présentent aucun signal non résolu.';status.append(note);
  const answer=document.createElement('pre');answer.className='docstatus';answer.style.whiteSpace='pre-wrap';answer.textContent=String(data.answer||'Aucune synthèse produite.');status.append(answer);
  const sourceMap=new Map((Array.isArray(data.sources)?data.sources:[]).filter(source=>source&&typeof source.marker==='string').map(source=>[source.marker,source]));
  const premiseReviewStates=new Map();
  const premiseTotal=(Array.isArray(data.claims)?data.claims:[]).reduce((total,claim)=>total+(Array.isArray(claim.premise_candidates)?claim.premise_candidates.length:0),0);
  const premiseReviewSummary=document.createElement('div');premiseReviewSummary.className='skillrow';
  const premiseReviewSummaryTitle=document.createElement('div');premiseReviewSummaryTitle.className='skillname';premiseReviewSummaryTitle.textContent='SUIVI HUMAIN DES PRÉMISSES · AUCUNE VALIDATION AUTOMATIQUE';
  const premiseReviewSummaryLine=document.createElement('div');premiseReviewSummaryLine.className='skillmeta';
  function updatePremiseReviewSummary(){
   let examined=0,needsEvidence=0,events=0;
   for(const record of premiseReviewStates.values()){
    if(record.state==='reviewed_not_validated')examined++;
    else if(record.state==='needs_more_evidence')needsEvidence++;
    events+=record.history.length;
   }
   const pending=Math.max(0,premiseTotal-examined-needsEvidence);
   premiseReviewSummaryLine.textContent='Total : '+premiseTotal+' · En attente : '+pending+' · Examinées, non validées : '+examined+' · Preuves supplémentaires requises : '+needsEvidence+' · Changements consignés dans cette session : '+events+' · Journal temporaire, non transmis à CORE.';
  }
  updatePremiseReviewSummary();
  premiseReviewSummary.append(premiseReviewSummaryTitle,premiseReviewSummaryLine);
  if(premiseTotal)status.append(premiseReviewSummary);
  for(const item of (Array.isArray(review.items)?review.items:[]).slice(0,12)){
   const row=document.createElement('div');row.className='skillrow';
   const title=document.createElement('div');title.className='skillname';title.textContent=String(item.risk_level||'risque')+' · §'+String(item.paragraph||'?')+' · '+String(item.basis||'signal');
   const detail=document.createElement('div');detail.className='skillmeta';detail.textContent=[item.source,item.kind,item.quote].filter(Boolean).map(String).join(' · ')+(Array.isArray(item.claim_ids)&&item.claim_ids.length?' · Affirmations : '+item.claim_ids.join(', '):'');
   row.append(title,detail);
   const source=sourceMap.get(String(item.source||''));
   if(source){
    const toggle=document.createElement('button');toggle.type='button';toggle.textContent='CONSULTER LA SOURCE';
    const panel=document.createElement('div');panel.className='docstatus';panel.hidden=true;
    const sourceTitle=document.createElement('div');sourceTitle.className='skillname';sourceTitle.textContent=String(source.marker)+' · '+String(source.title||'Source sans titre');
    const sourceKind=document.createElement('div');sourceKind.className='skillmeta';sourceKind.textContent=source.kind==='web'?'Source Web':source.kind==='local_index'?'Index local':'Livre hors ligne';
    const excerpt=document.createElement('pre');excerpt.className='docstatus';excerpt.style.whiteSpace='pre-wrap';excerpt.textContent=String(source.excerpt||item.quote||'Aucun extrait supplémentaire disponible.');
    panel.append(sourceTitle,sourceKind);
    if(source.published_at){const date=document.createElement('div');date.className='skillmeta';date.textContent='Publication : '+String(source.published_at);panel.append(date)}
    if(source.reference){const ref=document.createElement('div');ref.className='skillmeta';ref.textContent='Provenance : '+String(source.reference);panel.append(ref)}
    if(source.sha256){const hash=document.createElement('div');hash.className='skillmeta';hash.textContent='SHA-256 : '+String(source.sha256);panel.append(hash)}
    panel.append(excerpt);
    if(source.kind==='web'&&typeof source.url==='string'){
     try{
      const parsed=new URL(source.url);
      if(parsed.protocol==='https:'||parsed.protocol==='http:'){
       const link=document.createElement('a');link.href=parsed.href;link.target='_blank';link.rel='noopener noreferrer';link.textContent='OUVRIR LA SOURCE WEB';panel.append(link);
      }
     }catch{}
    }
    toggle.addEventListener('click',()=>{panel.hidden=!panel.hidden;toggle.textContent=panel.hidden?'CONSULTER LA SOURCE':'MASQUER LA SOURCE'});
    row.append(toggle,panel);
   }else{
    const unavailable=document.createElement('div');unavailable.className='skillmeta';unavailable.textContent='Métadonnées de source non disponibles pour ce signal.';row.append(unavailable);
   }
   status.append(row);
  }
  const claimHeading=document.createElement('div');claimHeading.className='skillname';claimHeading.textContent='EXAMEN PAR AFFIRMATION';status.append(claimHeading);
  const claimStatusLabels={supported:'ÉTAYÉE PAR LES EXTRAITS',inference_supported:'INFÉRENCE LIMITÉE ÉTAYÉE',contradicted:'CONTREDITE PAR AU MOINS UNE SOURCE',insufficient_evidence:'PREUVES INSUFFISANTES',ambiguous:'AMBIGUË'};
  for(const claim of (Array.isArray(data.claims)?data.claims:[]).slice(0,6)){
   const card=document.createElement('div');card.className='skillrow';
   const heading=document.createElement('div');heading.className='skillname';heading.textContent=String(claim.claim_id||'Affirmation')+' · §'+String(claim.paragraph||'?')+' · '+(claimStatusLabels[claim.status]||'STATUT INCONNU');
   const statement=document.createElement('div');statement.className='docstatus';statement.textContent=String(claim.claim||'');
   const reasoning=document.createElement('div');reasoning.className='skillmeta';reasoning.textContent='Inférence : '+String(claim.inference_assessment||'non évaluée')+' — '+String(claim.inference_reason||'')+' · Dépendances : '+(Array.isArray(claim.depends_on)&&claim.depends_on.length?claim.depends_on.join(', '):'aucune')+' ('+String(claim.dependency_assessment||'')+') · Relation des sources : '+String(claim.cross_source_relation||'')+' — '+String(claim.cross_source_reason||'');
   const logicReview=claim.logic_scope_review||{};
   const logicSignals=Array.isArray(logicReview.signals)?logicReview.signals:[];
   const logicLine=document.createElement('div');logicLine.className='skillmeta';
   logicLine.textContent='Portée / causalité : '+(logicSignals.length?'REVUE REQUISE · ':'aucun signal lexical détecté · ')+logicSignals.map(item=>String(item.code||'signal')+' ['+String(item.source||'source inconnue')+'] — '+String(item.detail||'')).join(' · ');
   const premiseBox=document.createElement('div');premiseBox.className='skillmeta';
   const premises=Array.isArray(claim.premise_candidates)?claim.premise_candidates:[];
   premiseBox.textContent=premises.length?'HYPOTHÈSES CANDIDATES — NON VÉRIFIÉES, NON UTILISABLES COMME PREUVES : '+premises.map(item=>'['+String(item.kind||'other')+'] '+String(item.premise||'')+' — '+String(item.reason||'')+' · appréciation du modèle (non vérifiée) : '+String(item.model_evidence_status||'unclear')+' · état CORE : '+String(item.core_support_status||'not_assessed')+' · sources à examiner : '+(Array.isArray(item.source_refs)&&item.source_refs.length?item.source_refs.join(', '):'aucune source identifiée')).join(' | '):'Aucune hypothèse candidate signalée (cela ne garantit pas leur absence).';
   const premiseEvidence=document.createElement('div');premiseEvidence.className='skillrow';
   if(premises.length){
    const premiseEvidenceTitle=document.createElement('div');premiseEvidenceTitle.className='skillname';premiseEvidenceTitle.textContent='EXAMINER LES EXTRAITS ASSOCIÉS · SANS VALIDATION AUTOMATIQUE';premiseEvidence.append(premiseEvidenceTitle);
    for(const [premiseIndex,premise] of premises.entries()){
     const premiseItem=document.createElement('div');premiseItem.className='skillmeta';
     premiseItem.textContent='Hypothèse : '+String(premise.premise||'')+' · marqueurs fournis pour examen seulement : '+(Array.isArray(premise.source_refs)&&premise.source_refs.length?premise.source_refs.join(', '):'aucun');
     premiseEvidence.append(premiseItem);
     const reviewKey=String(claim.claim_id||'claim')+':'+String(premiseIndex);
     const reviewStateLine=document.createElement('div');reviewStateLine.className='skillmeta';
     const reviewActions=document.createElement('div');reviewActions.className='doccontrols';
     const reviewNote=document.createElement('textarea');reviewNote.rows=2;reviewNote.maxLength=500;reviewNote.placeholder='Motif ou observation de revue (facultatif, 500 caractères maximum)';
     const reviewHistory=document.createElement('div');reviewHistory.className='skillmeta';
     const reviewSaveStatus=document.createElement('div');reviewSaveStatus.className='skillmeta';
     const saveReviewEvent=document.createElement('button');saveReviewEvent.type='button';saveReviewEvent.textContent='ARCHIVER LA DERNIÈRE DÉCISION';saveReviewEvent.disabled=true;
     async function persistPremiseReview(){
      const record=premiseReviewStates.get(reviewKey),event=record&&record.history.length?record.history[record.history.length-1]:null;
      if(!event||event.saved)return;
      if(!confirm('Archiver cette décision humaine dans KNOWLEDGE/Research ? Le fichier sera conservé localement et pourra être inclus dans les exports KNOWLEDGE. Aucun contenu PRIVATE ne sera utilisé et aucun statut scientifique ne sera modifié.'))return;
      saveReviewEvent.disabled=true;reviewSaveStatus.textContent='Archivage explicite en cours…';
      try{
       const response=await fetch('/api/research/review-log',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({
        confirm:true,query,
        candidate:{claim_id:String(claim.claim_id||'claim'),claim:String(claim.claim||''),premise_index:premiseIndex,premise:String(premise.premise||''),kind:String(premise.kind||'other'),model_evidence_status:String(premise.model_evidence_status||'unclear'),source_refs:Array.isArray(premise.source_refs)?premise.source_refs.slice(0,3):[]},
        event:{from:event.from,to:event.to,action:event.action,at:event.at,note:event.note||''}
       })});
       const result=await response.json();if(!response.ok)throw Error(result.error||'Archivage refusé');
       event.saved=true;event.archive_sha256=result.sha256||null;
       reviewSaveStatus.textContent='ARCHIVÉ · '+String(result.file_name||'fichier KNOWLEDGE')+' · SHA-256 '+String(result.sha256||'indisponible')+' · annotation humaine uniquement.';
       refreshPremiseReviewState();
      }catch(error){reviewSaveStatus.textContent='Archivage non confirmé : '+String(error.message||'erreur');saveReviewEvent.disabled=false}
     }
     saveReviewEvent.addEventListener('click',persistPremiseReview);
     function recordPremiseReview(nextState,actionLabel){
      const previous=premiseReviewStates.get(reviewKey)||{state:'unreviewed',history:[]};
      const note=String(reviewNote.value||'').trim().slice(0,500);
      const event={from:previous.state,to:nextState,action:actionLabel,at:new Date().toISOString(),note,saved:false};
      const history=previous.history.concat([event]).slice(-20);
      premiseReviewStates.set(reviewKey,{state:nextState,history});
      reviewSaveStatus.textContent='Décision locale non archivée. Utilisez « ARCHIVER » et confirmez pour la conserver.';
      refreshPremiseReviewState();
     }
     function refreshPremiseReviewState(){
      const record=premiseReviewStates.get(reviewKey)||{state:'unreviewed',history:[]};
      const state=record.state,last=record.history.length?record.history[record.history.length-1]:null;
      reviewStateLine.textContent=state==='reviewed_not_validated'?'ÉTAT HUMAIN : EXAMINÉE · NON VALIDÉE':state==='needs_more_evidence'?'ÉTAT HUMAIN : EXAMINÉE · PREUVES SUPPLÉMENTAIRES NÉCESSAIRES':'ÉTAT HUMAIN : EN ATTENTE D’EXAMEN';
      reviewHistory.textContent=record.history.length?'HISTORIQUE DE SESSION · '+record.history.map(event=>new Date(event.at).toLocaleString()+' · '+event.action+' · '+event.from+' → '+event.to+(event.note?' · Motif : '+event.note:'')+(event.saved?' · ARCHIVÉ':'')).join(' | '):'Aucune décision humaine consignée dans cette session.';
      saveReviewEvent.disabled=!last||Boolean(last.saved);
      updatePremiseReviewSummary();
     }
     const markReviewed=document.createElement('button');markReviewed.type='button';markReviewed.textContent='MARQUER EXAMINÉE · NON VALIDÉE';
     markReviewed.addEventListener('click',()=>recordPremiseReview('reviewed_not_validated','examinée, non validée'));
     const requestEvidence=document.createElement('button');requestEvidence.type='button';requestEvidence.textContent='PREUVES SUPPLÉMENTAIRES';
     requestEvidence.addEventListener('click',()=>recordPremiseReview('needs_more_evidence','preuves supplémentaires requises'));
     const resetReview=document.createElement('button');resetReview.type='button';resetReview.textContent='RÉINITIALISER L’ÉTAT';
     resetReview.addEventListener('click',()=>recordPremiseReview('unreviewed','retour à l’état en attente'));
     reviewActions.append(markReviewed,requestEvidence,resetReview,saveReviewEvent);
     refreshPremiseReviewState();
     premiseEvidence.append(reviewStateLine,reviewNote,reviewActions,reviewSaveStatus,reviewHistory);
     const refs=Array.isArray(premise.source_refs)?premise.source_refs:[];
     if(!refs.length){const none=document.createElement('div');none.className='skillmeta';none.textContent='Aucun extrait associé : la candidate doit être examinée sans attribution de source.';premiseEvidence.append(none)}
     for(const marker of refs){
      const source=sourceMap.get(String(marker));
      const sourceRow=document.createElement('div');sourceRow.className='skillrow';
      const sourceLabel=document.createElement('div');sourceLabel.className='skillmeta';
      sourceLabel.textContent=String(marker)+' · '+(source?String(source.title||'Source sans titre'):'métadonnées absentes')+' · référence de lecture, pas preuve de la prémisse';
      sourceRow.append(sourceLabel);
      if(source){
       const toggle=document.createElement('button');toggle.type='button';toggle.textContent='EXAMINER CET EXTRAIT';
       const panel=document.createElement('div');panel.className='docstatus';panel.hidden=true;
       const sourceKind=document.createElement('div');sourceKind.className='skillmeta';sourceKind.textContent=source.kind==='web'?'Source Web':source.kind==='local_index'?'Index local':'Livre hors ligne';
       const excerpt=document.createElement('pre');excerpt.className='docstatus';excerpt.style.whiteSpace='pre-wrap';excerpt.textContent=String(source.excerpt||'Extrait indisponible.');
       panel.append(sourceKind);
       if(source.published_at){const date=document.createElement('div');date.className='skillmeta';date.textContent='Publication : '+String(source.published_at);panel.append(date)}
       if(source.reference){const ref=document.createElement('div');ref.className='skillmeta';ref.textContent='Provenance : '+String(source.reference);panel.append(ref)}
       panel.append(excerpt);
       if(source.kind==='web'&&typeof source.url==='string'){
        try{const parsed=new URL(source.url);if(parsed.protocol==='https:'||parsed.protocol==='http:'){const link=document.createElement('a');link.href=parsed.href;link.target='_blank';link.rel='noopener noreferrer';link.textContent='OUVRIR LA SOURCE WEB';panel.append(link)}}catch{}
       }
       toggle.addEventListener('click',()=>{panel.hidden=!panel.hidden;toggle.textContent=panel.hidden?'EXAMINER CET EXTRAIT':'MASQUER L’EXTRAIT'});
       sourceRow.append(toggle,panel);
      }else{
       const missing=document.createElement('div');missing.className='skillmeta';missing.textContent='Extrait non présent dans les métadonnées de cette réponse; aucune source de remplacement ne sera inventée.';sourceRow.append(missing);
      }
      premiseEvidence.append(sourceRow);
     }
    }
   }
   const lineage=claim.evidence_lineage||{};
   const lineageBox=document.createElement('div');lineageBox.className='skillmeta';
   const direct=(Array.isArray(lineage.direct_sources)?lineage.direct_sources:[])
    .map(item=>String(item.source||'?')+' ['+String(item.status||'inconnu')+']').join(' · ')||'aucune source directe';
   const inherited=(Array.isArray(lineage.inherited_sources)?lineage.inherited_sources:[])
    .map(item=>String(item.source||'?')+' ['+String(item.status||'inconnu')+'] depuis '+String(item.origin_claim_id||'?')+' via '+(Array.isArray(item.via_claim_ids)?item.via_claim_ids.join(' → '):'?')).join(' · ')||'aucune source héritée';
   lineageBox.textContent='Traçabilité CORE · '+(lineage.status==='gap_detected'?'PRÉMISSE NON RÉSOLUE':'dans les prémisses fournies')+' · Directes : '+direct+' · Héritées : '+inherited;
   card.append(lineageBox);
   for(const gap of (Array.isArray(lineage.unresolved_premises)?lineage.unresolved_premises:[])){
    const gapRow=document.createElement('div');gapRow.className='skillmeta';
    gapRow.textContent='LACUNE · '+String(gap.claim_id||'?')+' · '+String(gap.status||'inconnu')+' · '+String(gap.reason||'');
    card.append(gapRow);
   }
   card.append(heading,statement,reasoning,logicLine,premiseBox);\n   if(premises.length)card.append(premiseEvidence);
   for(const check of (Array.isArray(claim.source_checks)?claim.source_checks:[])){
    const sourceRow=document.createElement('div');sourceRow.className='skillrow';
    const sourceMeta=document.createElement('div');sourceMeta.className='skillmeta';
    const verdict={supported:'soutient',contradicted:'contredit',insufficient_evidence:'ne suffit pas à établir',ambiguous:'rend ambigu'}[check.status]||'statut inconnu';
    sourceMeta.textContent=String(check.source||'Source inconnue')+' · '+verdict+' · '+String(check.reason||'');
    sourceRow.append(sourceMeta);
    const source=sourceMap.get(String(check.source||''));
    if(source){
     const toggle=document.createElement('button');toggle.type='button';toggle.textContent='VOIR L’EXTRAIT';
     const panel=document.createElement('div');panel.className='docstatus';panel.hidden=true;
     const sourceTitle=document.createElement('div');sourceTitle.className='skillname';sourceTitle.textContent=String(source.marker)+' · '+String(source.title||'Source sans titre');
     const excerpt=document.createElement('pre');excerpt.className='docstatus';excerpt.style.whiteSpace='pre-wrap';excerpt.textContent=String(source.excerpt||'Extrait indisponible.');
     panel.append(sourceTitle,excerpt);
     if(source.published_at){const date=document.createElement('div');date.className='skillmeta';date.textContent='Publication : '+String(source.published_at);panel.append(date)}
     if(source.reference){const ref=document.createElement('div');ref.className='skillmeta';ref.textContent='Provenance : '+String(source.reference);panel.append(ref)}
     if(source.kind==='web'&&typeof source.url==='string'){
      try{const parsed=new URL(source.url);if(parsed.protocol==='https:'||parsed.protocol==='http:'){const link=document.createElement('a');link.href=parsed.href;link.target='_blank';link.rel='noopener noreferrer';link.textContent='OUVRIR LA SOURCE WEB';panel.append(link)}}catch{}
     }
     toggle.addEventListener('click',()=>{panel.hidden=!panel.hidden;toggle.textContent=panel.hidden?'VOIR L’EXTRAIT':'MASQUER L’EXTRAIT'});
     sourceRow.append(toggle,panel);
    }else{
     const missing=document.createElement('div');missing.className='skillmeta';missing.textContent='Extrait non fourni dans cette réponse.';sourceRow.append(missing);
    }
    card.append(sourceRow);
   }
   status.append(card);
  }
  if(!Array.isArray(data.claims)||!data.claims.length){const empty=document.createElement('div');empty.className='skillmeta';empty.textContent='Aucun verdict individuel disponible; le statut reste non vérifié.';status.append(empty)}
 }catch(error){status.textContent='Synthèse/audit indisponible : '+String(error.message||'erreur')}
 finally{button.disabled=false}
}
$('research-analyze').addEventListener('click',synthesizeResearchAnswer);
$('research-prepare').addEventListener('click',prepareResearchDossier);
$('research-search').addEventListener('click',searchResearchSources);
$('research-query').addEventListener('keydown',event=>{if(event.key==='Enter'){event.preventDefault();searchResearchSources()}});
async function loadReviewLog(){
 const status=$('review-log-status'),root=$('review-log-list'),detail=$('review-log-detail');
 root.replaceChildren();detail.replaceChildren();status.textContent='Lecture du journal KNOWLEDGE/Research…';
 try{
  const response=await fetch('/api/research/review-log?limit=100',{cache:'no-store'});
  const data=await response.json();if(!response.ok)throw Error(data.error||'Journal indisponible');
  const entries=Array.isArray(data.entries)?data.entries:[];
  status.textContent=entries.length+' décision(s) archivée(s) · '+data.category+' · PRIVATE exclu.';
  for(const entry of entries){
   const row=document.createElement('div');row.className='skillrow';
   const select=document.createElement('input');select.type='checkbox';select.className='review-log-select';select.value=String(entry.file_name||'');select.setAttribute('aria-label','Sélectionner cette décision pour export');
   const title=document.createElement('div');title.className='skillname';title.textContent=String(entry.claim_id||'Affirmation')+' · '+String(entry.decision||'état inconnu');
   const premise=document.createElement('div');premise.className='skillmeta';premise.textContent=String(entry.premise||'Prémisse indisponible');
   const meta=document.createElement('div');meta.className='skillmeta';meta.textContent=String(entry.at||'Date inconnue')+' · '+String(entry.integrity||'intégrité inconnue')+' · '+String(entry.file_name||'');
   const digest=document.createElement('div');digest.className='skillmeta';digest.textContent='SHA-256 : '+String(entry.sha256||'indisponible');
   const open=document.createElement('button');open.type='button';open.textContent='CONSULTER';open.addEventListener('click',()=>readReviewLog(entry.file_name));
   row.append(select,title,premise,meta,digest,open);root.append(row);
  }
  if(!entries.length)root.textContent='Aucune décision archivée trouvée.';
 }catch(error){status.textContent='Lecture du journal impossible : '+String(error.message||'erreur')}
}
async function readReviewLog(fileName){
 const detail=$('review-log-detail');detail.replaceChildren();detail.textContent='Vérification et lecture du fichier…';
 try{
  const response=await fetch('/api/research/review-log/item?name='+encodeURIComponent(fileName),{cache:'no-store'});
  const data=await response.json();if(!response.ok)throw Error(data.error||'Lecture refusée');
  const record=data.record||{},candidate=record.candidate||{},decision=record.decision||{};
  detail.replaceChildren();
  const heading=document.createElement('div');heading.className='skillname';heading.textContent='DÉCISION ARCHIVÉE · '+String(data.integrity||'intégrité inconnue').toUpperCase();
  const body=document.createElement('pre');body.className='docstatus';body.style.whiteSpace='pre-wrap';body.style.overflowWrap='anywhere';
  body.textContent='Affirmation : '+String(candidate.claim||'')+'\nPrémisse : '+String(candidate.premise||'')+'\nCatégorie : '+String(candidate.kind||'')+'\nÉvaluation du modèle : '+String(candidate.model_evidence_status||'')+'\nDécision humaine : '+String(decision.from||'')+' → '+String(decision.to||'')+'\nAction : '+String(decision.action||'')+'\nDate : '+String(decision.at||'')+'\nMotif : '+String(decision.note||'')+'\nRéférences de lecture : '+(Array.isArray(candidate.source_refs)?candidate.source_refs.join(', '):'')+'\nSHA-256 : '+String(data.sha256||'');
  const warning=document.createElement('div');warning.className='skillmeta';warning.textContent='Annotation humaine uniquement. Le contrôle d’empreinte compare le contenu au manifeste local; il ne prouve ni l’identité de l’auteur ni l’absence de falsification.';
  detail.append(heading,body,warning);
 }catch(error){detail.textContent='Lecture non confirmée : '+String(error.message||'erreur')}
}
$('review-log-refresh').addEventListener('click',loadReviewLog);
$('review-log-export').addEventListener('click',async()=>{
 const names=[...document.querySelectorAll('.review-log-select:checked')].map(item=>item.value);
 if(!names.length){$('review-log-status').textContent='Sélectionnez au moins une décision.';return}
 if(!confirm('Exporter '+names.length+' décision(s) ? Aucun fichier PRIVATE ne sera inclus.'))return;
 const button=$('review-log-export');button.disabled=true;$('review-log-status').textContent='Préparation de l’archive…';
 try{
  const response=await fetch('/api/research/review-log/export',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({confirm:true,file_names:names}),cache:'no-store'});
  if(!response.ok){const error=await response.json();throw Error(error.error||'Export refusé')}
  const blob=await response.blob(),url=URL.createObjectURL(blob),anchor=document.createElement('a');anchor.href=url;anchor.download='ORION-human-review-'+new Date().toISOString().replace(/[:.]/g,'-')+'.zip';document.body.append(anchor);anchor.click();anchor.remove();URL.revokeObjectURL(url);
  $('review-log-status').textContent='Archive préparée. Vérifiez MANIFEST.json et MANIFEST.sha256 après transfert.';
 }catch(error){$('review-log-status').textContent='Export non confirmé : '+String(error.message||'erreur')}
 finally{button.disabled=false}
});
async function searchKiwix(){
 const query=$('kiwix-query').value.trim(),root=$('kiwix-results');
 $('kiwix-status').textContent='Consultation du catalogue OPDS Kiwix…';root.replaceChildren();
 try{
  const params=new URLSearchParams();if(query)params.set('q',query);
  const r=await fetch('/api/kiwix/catalogue?'+params.toString(),{cache:'no-store'});
  const data=await r.json();if(!r.ok)throw Error(data.error||'Catalogue indisponible');
  kiwixEntries=data.entries||[];const statusResponse=await fetch('/api/kiwix/status',{cache:'no-store'});const localStatus=await statusResponse.json();const localBooks=new Map((localStatus.books||[]).filter(item=>item.offline_available).map(item=>[item.sha256,item]));$('kiwix-status').textContent=kiwixEntries.length+' ressource(s) trouvée(s). Le SHA-256 est lu dans le catalogue ou les métadonnées officielles avant l’acquisition.';
  for(const entry of kiwixEntries){
   const row=document.createElement('div');row.className='skillrow';
   const title=document.createElement('div');title.className='skillname';title.textContent=entry.title||'Livre sans titre';
   const meta=document.createElement('div');meta.className='skillmeta';
   const size=entry.size_bytes==null?'Taille inconnue':(entry.size_bytes/1073741824).toFixed(2)+' Gio';
   meta.textContent=(entry.language||'Langue inconnue')+' · '+(entry.author||'Auteur inconnu')+' · '+size;
   const description=document.createElement('div');description.className='docstatus';description.textContent=(entry.description||'Aucune description fournie.').slice(0,360);
   const button=document.createElement('button');button.type='button';button.textContent=entry.sha256?'TÉLÉCHARGER':'TÉLÉCHARGER · SHA À RÉCUPÉRER';
   const localBook=localBooks.get(entry.sha256);if(localBook){button.textContent='DÉJÀ ARCHIVÉ';button.disabled=true}else{button.disabled=false}
   button.addEventListener('click',async()=>{
    const approval='Télécharger « '+(entry.title||'Livre Kiwix')+' » ?\nLangue : '+(entry.language||'inconnue')+'\nTaille : '+size+'\nLe téléchargement sera repris si possible et rejeté si le SHA-256 ou la signature ZIM ne correspondent pas.';
    if(!confirm(approval))return;
    button.disabled=true;$('kiwix-status').textContent='Téléchargement et vérification de « '+(entry.title||'Livre Kiwix')+' »…';
    try{
     const downloadPayload={entry,confirm:true};if(entry.size_bytes!=null)downloadPayload.confirmed_size_bytes=entry.size_bytes;
     let response=await fetch('/api/kiwix/download',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(downloadPayload)});
     let result=await response.json();
     if(response.status===409&&result.confirmation_required){
      const actualSize=Number(result.size_bytes),actualLabel=(actualSize/1073741824).toFixed(2)+' Gio';
      if(!confirm('La taille vérifiée de cette archive est de '+actualLabel+'. Confirmer le téléchargement ?'))throw Error('Téléchargement annulé après affichage de la taille exacte.');
      downloadPayload.confirmed_size_bytes=actualSize;
      response=await fetch('/api/kiwix/download',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(downloadPayload)});
      result=await response.json();
     }
     if(!response.ok)throw Error(result.error||result.message||'Téléchargement refusé');
     $('kiwix-status').textContent='Archive vérifiée et enregistrée : '+result.title+' · '+result.size_bytes+' octets · SHA-256 '+result.sha256;
     button.textContent='ENREGISTRÉ · VÉRIFIÉ';
     row.append(createKiwixOpenButton(result.sha256));
    }catch(error){$('kiwix-status').textContent='Acquisition non terminée : '+String(error.message||'erreur');button.disabled=false}
   });
   row.append(title,meta,description,button);if(localBook)row.append(createKiwixOpenButton(localBook.sha256));root.append(row);
  }
  if(!kiwixEntries.length)root.textContent='Aucun résultat dans cette page du catalogue.';
 }catch(error){$('kiwix-status').textContent='Catalogue Kiwix indisponible : '+String(error.message||'erreur')}
}

$('kiwix-search').addEventListener('click',searchKiwix);
async function autoAcquireKiwix(){if(!confirm('Autoriser ORION à sélectionner et télécharger séquentiellement les ressources utiles, dans un plafond cumulatif de 2 Gio ? Elles seront consultables dans la bibliothèque ORION sans application Kiwix.'))return;$('kiwix-status').textContent='CORE analyse les lacunes documentaires…';$('kiwix-auto').disabled=true;try{const r=await fetch('/api/kiwix/auto-acquire',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({confirm:true,query:$('kiwix-query').value.trim()})});const data=await r.json();if(!r.ok)throw Error(data.error||'Acquisition refusée');$('kiwix-status').textContent='Sélection : '+(data.selected||[]).length+' · téléchargements vérifiés : '+(data.downloaded||[]).length+' · espace utilisé : '+(Number(data.used_bytes||0)/1073741824).toFixed(2)+' / 2 Gio. '+(data.skipped||[]).slice(0,3).join(' | ');await searchKiwix()}catch(error){$('kiwix-status').textContent='Acquisition automatique indisponible : '+String(error.message||'erreur')}finally{$('kiwix-auto').disabled=false}}
$('kiwix-auto').addEventListener('click',autoAcquireKiwix);
async function searchKiwixLocal(){const query=$('kiwix-local-query').value.trim(),root=$('kiwix-local-results');root.replaceChildren();$('kiwix-article').textContent='';if(!query){root.textContent='Saisissez un terme.';return}root.textContent='Recherche dans les index ZIM…';try{const params=new URLSearchParams({q:query});const r=await fetch('/api/kiwix/search?'+params.toString(),{cache:'no-store'});const data=await r.json();if(!r.ok)throw Error(data.error||'Recherche indisponible');root.replaceChildren();for(const match of data.results||[]){const row=document.createElement('div');row.className='skillrow';const title=document.createElement('div');title.className='skillname';title.textContent=match.title||match.path;const meta=document.createElement('div');meta.className='skillmeta';meta.textContent=match.book_title+' · '+match.path;const snippet=document.createElement('div');snippet.className='docstatus';snippet.textContent=match.snippet||'';const button=document.createElement('button');button.type='button';button.textContent='LIRE';button.addEventListener('click',()=>readKiwixArticle(match.sha256,match.path));row.append(title,meta,snippet,button);root.append(row)}if(!root.children.length)root.textContent='Aucun résultat.'}catch(error){root.textContent='Recherche hors ligne indisponible : '+String(error.message||'erreur')}}
async function readKiwixArticle(digest,path){$('kiwix-article').textContent='Lecture…';try{const params=new URLSearchParams({sha256:digest,path});const r=await fetch('/api/kiwix/article?'+params.toString(),{cache:'no-store'});const data=await r.json();if(!r.ok)throw Error(data.error||'Article indisponible');$('kiwix-article').textContent=data.title+'\n\n'+data.text+(data.truncated?'\n\n[Extrait tronqué pour préserver la mémoire de l’appareil.]':'')}catch(error){$('kiwix-article').textContent='Lecture impossible : '+String(error.message||'erreur')}}
$('kiwix-local-search').addEventListener('click',searchKiwixLocal);
async function importDocument(){const file=$('docfile').files[0];if(!file){$('docstatus').textContent='Choisissez d’abord un fichier.';return}if(file.size<1||file.size>12*1024*1024){$('docstatus').textContent='Le fichier doit peser entre 1 octet et 12 Mio.';return}$('docstatus').textContent='Import en cours…';activeDocumentToken=null;$('docchunks').replaceChildren();$('doc-save').disabled=true;try{const ocr=$('dococr').checked?'1':'0';const r=await fetch('/api/document/import?ocr='+ocr,{method:'POST',headers:{'Content-Type':'application/octet-stream','X-ORION-File-Name':encodeURIComponent(file.name)},body:file});const data=await r.json();if(!r.ok)throw Error(data.error||'Import refusé');activeDocumentToken=data.document_token||null;$('docstatus').textContent=data.file_name+' · '+data.status+' · '+data.language+(data.warnings&&data.warnings.length?' · '+data.warnings.join(' / '):'');for(const chunk of data.chunks||[]){const row=document.createElement('label');row.className='docchunk';const check=document.createElement('input');check.type='checkbox';check.value=chunk.id;const text=document.createElement('span');text.textContent=(chunk.index+1)+'. '+chunk.text;row.append(check,text);$('docchunks').append(row)}$('doc-save').disabled=!(data.chunks||[]).length}catch(e){$('docstatus').textContent='Import indisponible : '+String(e.message||'erreur')}}
$('doc-import').addEventListener('click',importDocument);
$('doc-save').addEventListener('click',async()=>{const ids=[...$('docchunks').querySelectorAll('input:checked')].map(item=>item.value);if(!ids.length){$('docstatus').textContent='Cochez au moins un extrait à enregistrer.';return}try{const r=await fetch('/api/document/save',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({chunk_ids:ids,document_token:activeDocumentToken,confirm:true})});const data=await r.json();if(!r.ok)throw Error(data.error||'Enregistrement refusé');$('docstatus').textContent=String(data.saved)+' extrait(s) enregistré(s) explicitement.';status()}catch(e){$('docstatus').textContent='Enregistrement refusé : '+String(e.message||'erreur')}});
loadSkills();loadAutomations();checkMemory();status();history();loadReviewLog();setInterval(()=>{status();loadAutomations()},15000);
</script></body></html>"""


class OrionWebConsole:
    def __init__(self, runtime, host: str = "127.0.0.1", port: int = 8002, *, revocation_handler=None):
        if host not in ("127.0.0.1", "localhost", "::1"):
            raise ValueError("La console ORION doit rester liée à localhost.")
        if not 0 <= int(port) <= 65535:
            raise ValueError("Port invalide.")
        self.runtime = runtime
        self.authenticator = OrionBridgeAuthenticator(runtime.data_root)
        self.host = host
        self.port = int(port)
        self._server = None
        self._thread = None
        self._lifecycle_lock = threading.RLock()
        self._chat_lock = threading.Lock()
        self._document_lock = threading.Lock()
        # Optional security adapter; absent configuration keeps the route closed.
        self.revocation_handler = revocation_handler

    def start(self, *, open_browser: bool = True) -> str:
        """Serialize listener creation against concurrent start/stop calls."""
        with self._lifecycle_lock:
            return self._start_locked(open_browser=open_browser)

    def _start_locked(self, *, open_browser: bool = True) -> str:
        if self._server is not None:
            raise RuntimeError("La console ORION est déjà démarrée.")
        owner = self

        class Server(ThreadingHTTPServer):
            # Drain active requests explicitly with a deadline; never let a slow
            # model request block Termux shutdown indefinitely.
            daemon_threads = True
            block_on_close = False
            allow_reuse_address = True

            def __init__(self, *args, **kwargs):
                self.request_capacity = MAX_CONCURRENT_REQUESTS
                self.request_slots = threading.BoundedSemaphore(self.request_capacity)
                super().__init__(*args, **kwargs)

            def process_request(self, request, client_address):
                # Never create an unbounded number of handler threads. Reject
                # excess connections before parsing attacker-controlled input.
                if not self.request_slots.acquire(blocking=False):
                    try:
                        request.sendall(
                            b"HTTP/1.1 503 Service Unavailable\\r\\n"
                            b"Connection: close\\r\\n"
                            b"Content-Length: 0\\r\\n"
                            b"Retry-After: 1\\r\\n\\r\\n"
                        )
                    except OSError:
                        pass
                    finally:
                        self.shutdown_request(request)
                    return
                try:
                    super().process_request(request, client_address)
                except BaseException:
                    self.request_slots.release()
                    raise

            def process_request_thread(self, request, client_address):
                try:
                    super().process_request_thread(request, client_address)
                finally:
                    self.request_slots.release()

        class Handler(BaseHTTPRequestHandler):
            server_version = "ORION"
            sys_version = ""

            def setup(self):
                super().setup()
                self.request.settimeout(30)

            def log_message(self, _fmt, *args):
                return

            def _json(self, status, payload):
                body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
                self.send_response(status)
                self.send_header("Content-Type", "application/json; charset=utf-8")
                self.send_header("Content-Length", str(len(body)))
                self.send_header("Cache-Control", "no-store")
                self.send_header("X-Content-Type-Options", "nosniff")
                self.end_headers()
                self.wfile.write(body)

            def _local_request(self):
                # Parse the complete authority, not a colon-split hostname:
                # validate the port and reject user-info / malformed authorities.
                host_header = self.headers.get("Host", "")
                try:
                    host = urlsplit("//" + host_header)
                    if (host.username is not None or host.password is not None or
                        host.hostname not in ("127.0.0.1", "localhost", "::1") or
                        (host.port if host.port is not None else 80) != owner.port or host.path or
                        host.query or host.fragment):
                        return False
                except ValueError:
                    return False
                origin = self.headers.get("Origin")
                if origin:
                    try:
                        parsed = urlsplit(origin)
                        if (parsed.scheme != "http" or
                            parsed.hostname not in ("127.0.0.1", "localhost", "::1") or
                            parsed.username is not None or parsed.password is not None or
                            (parsed.port if parsed.port is not None else 80) != owner.port or parsed.path or
                            parsed.query or parsed.fragment):
                            return False
                    except ValueError:
                        return False
                return True

            def do_GET(self):
                if not self._local_request():
                    return self._json(403, {"error": "Accès local uniquement."})
                from urllib.parse import parse_qs
                route = urlsplit(self.path)
                if route.path == "/api/auth/challenge":
                    nonce = parse_qs(route.query).get("nonce", [""])[0]
                    try:
                        return self._json(200, owner.authenticator.challenge(nonce))
                    except ValueError:
                        return self._json(400, {"error": "Challenge invalide."})
                if (route.path.startswith("/api/") or route.path == "/health") and not owner.authenticator.authenticate_token(
                    self.headers.get("Authorization", "").removeprefix("Bearer ").strip()
                    if self.headers.get("Authorization", "").startswith("Bearer ") else None
                ):
                    return self._json(401, {"error": "Authentification bridge requise."})
                if route.path == "/health":
                    return self._json(200, {"status": "ok", "service": "orion-termux-runtime"})
                if self.path == "/":
                    body = _PAGE.encode("utf-8")
                    self.send_response(200)
                    self.send_header("Content-Type", "text/html; charset=utf-8")
                    self.send_header("Content-Length", str(len(body)))
                    self.send_header("Cache-Control", "no-store")
                    self.send_header("Content-Security-Policy", "default-src 'self'; style-src 'unsafe-inline'; script-src 'unsafe-inline'; connect-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'")
                    self.end_headers()
                    self.wfile.write(body)
                elif self.path == "/api/status":
                    self._json(200, owner.runtime.status())
                elif route.path == "/api/research/review-log":
                    try:
                        result = owner.runtime.invoke_service("knowledge", "list_review_logs", limit=100)
                        return self._json(200, result)
                    except (ValueError, OSError) as error:
                        return self._json(400, {"error": str(error)[:240]})
                    except Exception:
                        return self._json(503, {"error": "Lecture du journal de revue indisponible."})
                elif route.path == "/api/research/review-log/item":
                    name = parse_qs(route.query).get("name", [""])[0]
                    if not isinstance(name, str) or len(name) > 180:
                        return self._json(400, {"error": "Nom de journal invalide."})
                    try:
                        result = owner.runtime.invoke_service("knowledge", "read_review_log", name)
                        return self._json(200, result)
                    except FileNotFoundError:
                        return self._json(404, {"error": "Journal de revue introuvable."})
                    except (ValueError, OSError) as error:
                        return self._json(400, {"error": str(error)[:240]})
                    except Exception:
                        return self._json(503, {"error": "Lecture du journal de revue indisponible."})
                elif route.path == "/api/research/search":
                    query = parse_qs(route.query).get("q", [""])[0]
                    if not isinstance(query, str) or not 2 <= len(query) <= 240 or any(ord(char) < 32 for char in query):
                        return self._json(400, {"error": "Recherche invalide : 2 à 240 caractères requis."})
                    try:
                        result = owner.runtime.invoke_service(
                            "research", "search_sources", query, include_web=True, limit=5
                        )
                        self._json(200, result)
                    except ValueError as error:
                        return self._json(400, {"error": str(error)[:240]})
                    except Exception:
                        return self._json(503, {"error": "Recherche coordonnée indisponible."})
                elif route.path == "/api/kiwix/status":
                    self._json(200, owner.runtime.invoke_service("knowledge", "status")["kiwix"])
                elif route.path == "/api/kiwix/search":
                    query = parse_qs(route.query).get("q", [""])[0]
                    if len(query) > 160:
                        return self._json(400, {"error": "Recherche trop longue."})
                    try:
                        self._json(200, owner.runtime.invoke_service("knowledge", "kiwix_search", query, limit=20))
                    except FileNotFoundError as error:
                        self._json(503, {"error": str(error)[:240]})
                    except Exception:
                        self._json(400, {"error": "Recherche dans la bibliothèque ORION impossible."})
                elif route.path == "/api/kiwix/article":
                    params = parse_qs(route.query)
                    try:
                        self._json(200, owner.runtime.invoke_service(
                            "knowledge", "kiwix_article", params.get("sha256", [""])[0],
                            params.get("path", [""])[0]
                        ))
                    except FileNotFoundError as error:
                        self._json(503, {"error": str(error)[:240]})
                    except PermissionError as error:
                        self._json(403, {"error": str(error)[:240]})
                    except Exception:
                        self._json(400, {"error": "Article indisponible dans la bibliothèque ORION."})
                elif route.path == "/api/kiwix/catalogue":
                    from urllib.parse import parse_qs
                    query = parse_qs(route.query).get("q", [""])[0]
                    if len(query) > 120:
                        return self._json(400, {"error": "Recherche Kiwix trop longue."})
                    try:
                        result = owner.runtime.invoke_service("knowledge", "kiwix_catalogue", query=query, limit=50)
                        self._json(200, result)
                    except Exception:
                        self._json(503, {"error": "Catalogue OPDS indisponible."})
                elif route.path == "/api/federation/authority-manifest":
                    try:
                        self._json(200, owner.runtime.federation_authority_manifest_bundle())
                    except PermissionError:
                        self._json(404, {"error": "Manifeste d'autorité non provisionné."})
                    except Exception:
                        self._json(503, {"error": "Manifeste d'autorité indisponible."})
                elif self.path == "/api/skills":
                    self._json(200, {"skills": owner.runtime.skill_catalog()})
                elif self.path == "/api/memory/health":
                    try:
                        self._json(200, owner.runtime.memory_integrity_report())
                    except Exception:
                        self._json(503, {"error": "Diagnostic mémoire indisponible."})
                elif self.path == "/api/automations":
                    try:
                        rules = [{
                            "id": rule.rule_id, "skill_id": rule.skill_id,
                            "interval_minutes": rule.interval_minutes, "enabled": rule.enabled,
                            "last_run_ms": rule.last_run_ms, "last_result": rule.last_result,
                        } for rule in owner.runtime.skills.automation.all()]
                        history = [{
                            "timestamp_ms": event.timestamp_ms, "rule_id": event.rule_id,
                            "skill_id": event.skill_id, "status": event.status, "message": event.message,
                        } for event in owner.runtime.skills.automation.history(20)]
                        self._json(200, {"rules": rules, "history": history,
                            "execution_mode": "manual", "background_scheduler": False})
                    except Exception:
                        self._json(503, {"error": "Automatisations indisponibles."})
                elif urlsplit(self.path).path == "/api/history":
                    from urllib.parse import parse_qs
                    query = parse_qs(urlsplit(self.path).query)
                    try:
                        limit = int(query.get("limit", ["50"])[0])
                    except (TypeError, ValueError):
                        return self._json(400, {"error": "Limite invalide."})
                    if not 1 <= limit <= 100:
                        return self._json(400, {"error": "Limite hors bornes."})
                    self._json(200, {"messages": owner.runtime.conversation_history(limit)})
                else:
                    self._json(404, {"error": "Introuvable."})

            def do_POST(self):
                if not self._local_request():
                    return self._json(403, {"error": "Accès local uniquement."})
                # This server deliberately supports Content-Length framing only.
                # Reject ambiguous/chunked framing before reading any request body.
                if self.headers.get("Transfer-Encoding") is not None:
                    return self._json(400, {"error": "Encadrement HTTP non pris en charge."})
                content_lengths = self.headers.get_all("Content-Length", [])
                if len(content_lengths) > 1:
                    return self._json(400, {"error": "Longueur HTTP ambiguë."})
                authorization = self.headers.get("Authorization", "")
                supplied_token = authorization[len("Bearer "):].strip() if authorization.startswith("Bearer ") else None
                if not urlsplit(self.path).path.startswith("/api/") or not owner.authenticator.authenticate_token(supplied_token):
                    return self._json(401, {"error": "Authentification bridge requise."})
                if urlsplit(self.path).path == "/api/federation/revocations":
                    if owner.revocation_handler is None:
                        return self._json(503, {"error": "Service de révocation non configuré."})
                    if self.headers.get("Transfer-Encoding"):
                        return self._json(400, {"error": "Encadrement HTTP non pris en charge."})
                    content_type = self.headers.get("Content-Type", "").split(";")[0].strip().lower()
                    if content_type != "application/orion-federation-revocation+json":
                        return self._json(415, {"error": "Type de révocation non pris en charge."})
                    try:
                        length = int(self.headers.get("Content-Length", "0"))
                    except (TypeError, ValueError):
                        return self._json(400, {"error": "Longueur invalide."})
                    if not 1 <= length <= 16 * 1024:
                        return self._json(413, {"error": "Événement vide ou trop volumineux."})
                    raw_event = self.rfile.read(length)
                    if len(raw_event) != length:
                        return self._json(400, {"error": "Événement incomplet."})
                    try:
                        response = owner.revocation_handler.handle(raw_event)
                    except Exception:
                        return self._json(503, {"error": "Traitement de révocation indisponible."})
                    self.send_response(response.status_code)
                    self.send_header("Content-Type", response.content_type)
                    self.send_header("Content-Length", str(len(response.body)))
                    self.send_header("Cache-Control", "no-store")
                    self.send_header("X-Content-Type-Options", "nosniff")
                    self.end_headers()
                    if response.body:
                        self.wfile.write(response.body)
                    return
                if urlsplit(self.path).path == "/api/document/import":
                    content_type = self.headers.get("Content-Type", "").split(";")[0].strip().lower()
                    allowed_document_types = {
                        "application/octet-stream", "application/pdf", "text/plain",
                        "text/markdown", "text/x-markdown", "text/csv", "application/csv",
                        "application/json", "text/html",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "application/vnd.oasis.opendocument.text",
                    }
                    if content_type not in allowed_document_types:
                        return self._json(415, {"error": "Type de document non pris en charge."})
                    try:
                        length = int(self.headers.get("Content-Length", "0"))
                    except ValueError:
                        return self._json(400, {"error": "Longueur invalide."})
                    if not 1 <= length <= 12 * 1024 * 1024:
                        return self._json(413, {"error": "Document vide ou supérieur à 12 Mio."})
                    from urllib.parse import parse_qs, unquote
                    raw_name = self.headers.get("X-ORION-File-Name", "")
                    name = unquote(raw_name)
                    if (not name or len(name) > 120 or "/" in name or chr(92) in name or
                        any(ord(ch) < 32 or ord(ch) == 127 for ch in name)):
                        return self._json(400, {"error": "Nom de fichier invalide."})
                    query = parse_qs(urlsplit(self.path).query)
                    allow_ocr = query.get("ocr", ["0"])[0] == "1"
                    try:
                        document_bytes = self.rfile.read(length)
                        if len(document_bytes) != length:
                            return self._json(400, {"error": "Document incomplet."})
                        with owner._document_lock:
                            result = owner.runtime.import_document_bytes(
                                name, document_bytes, allow_ocr=allow_ocr
                            )
                            document_token = owner.runtime.last_document_token
                    except (ValueError, OSError):
                        return self._json(400, {"error": "Import de document refusé."})
                    chunks = [{
                        "id": item.id, "index": item.index, "text": item.text[:420]
                    } for item in result.chunks[:40]]
                    return self._json(200, {
                        "status": result.status.value, "file_name": result.file_name,
                        "document_token": document_token,
                        "format": result.format, "language": result.language.value,
                        "warnings": list(result.warnings)[:8], "chunks": chunks,
                    })
                if self.path in ("/api/voice/enable", "/api/voice/listen", "/api/voice/speak", "/api/skills/grant", "/api/skills/revoke", "/api/skills/enable", "/api/skills/disable", "/api/automations/create", "/api/automations/enable", "/api/automations/disable", "/api/automations/delete", "/api/automations/run", "/api/memory/recover", "/api/document/save", "/api/kiwix/download", "/api/kiwix/open", "/api/kiwix/auto-acquire", "/api/research/prepare", "/api/research/confirm", "/api/research/answer", "/api/research/review-log", "/api/research/review-log/export"):
                    if self.headers.get("Content-Type", "").split(";")[0].strip().lower() != "application/json":
                        return self._json(415, {"error": "JSON requis."})
                    try:
                        length = int(self.headers.get("Content-Length", "0"))
                        body_limit = MAX_CONTROL_BODY
                        if not 1 <= length <= body_limit:
                            return self._json(413, {"error": "Requête de contrôle trop volumineuse."})
                        payload = json.loads(self.rfile.read(length).decode("utf-8"))
                        if not isinstance(payload, dict):
                            raise ValueError()
                    except (TypeError, ValueError, UnicodeDecodeError, json.JSONDecodeError):
                        return self._json(400, {"error": "Requête vocale invalide."})
                    if self.path == "/api/research/review-log/export":
                        if payload.get("confirm") is not True:
                            return self._json(400, {"error": "Confirmation explicite requise avant export."})
                        try:
                            result = owner.runtime.invoke_service("knowledge", "export_review_logs", payload.get("file_names"))
                            archive_bytes = result.get("archive")
                            if not isinstance(archive_bytes, bytes) or not archive_bytes:
                                raise ValueError("Archive vide ou invalide.")
                            self.send_response(200)
                            self.send_header("Content-Type", "application/zip")
                            self.send_header("Content-Disposition", 'attachment; filename="ORION-human-review.zip"')
                            self.send_header("Content-Length", str(len(archive_bytes)))
                            self.send_header("Cache-Control", "no-store")
                            self.send_header("X-Content-Type-Options", "nosniff")
                            self.send_header("X-ORION-Manifest-SHA256", result["manifest_sha256"])
                            self.end_headers()
                            self.wfile.write(archive_bytes)
                            return
                        except FileNotFoundError:
                            return self._json(404, {"error": "Une décision sélectionnée est introuvable."})
                        except (ValueError, OSError) as error:
                            return self._json(400, {"error": str(error)[:240]})
                        except Exception:
                            return self._json(503, {"error": "Export du journal indisponible."})
                    if self.path == "/api/research/review-log":
                        if payload.get("confirm") is not True:
                            return self._json(400, {"error": "Consentement explicite requis avant archivage."})
                        candidate, event = payload.get("candidate"), payload.get("event")
                        if not isinstance(candidate, dict) or not isinstance(event, dict):
                            return self._json(400, {"error": "Métadonnées de revue invalides."})
                        claim_id, claim = candidate.get("claim_id"), candidate.get("claim")
                        premise, kind = candidate.get("premise"), candidate.get("kind")
                        index, model_status = candidate.get("premise_index"), candidate.get("model_evidence_status")
                        if (not isinstance(claim_id, str) or not 1 <= len(claim_id) <= 32
                                or not isinstance(claim, str) or not 1 <= len(claim) <= 1200
                                or not isinstance(premise, str) or not 1 <= len(premise) <= 600
                                or type(index) is not int or not 0 <= index <= 1
                                or not isinstance(kind, str) or kind not in {"causal_link", "representativeness", "temporal_continuity", "mechanism", "definition_equivalence", "baseline_condition", "alternative_explanation", "normative_value", "other"}
                                or not isinstance(model_status, str) or model_status not in {"explicitly_stated", "partially_supported", "not_found", "contradicted", "unclear"}):
                            return self._json(400, {"error": "Candidate de prémisse hors limites."})
                        previous_state, next_state = event.get("from"), event.get("to")
                        allowed_states = {"unreviewed", "reviewed_not_validated", "needs_more_evidence"}
                        note, action, timestamp = event.get("note", ""), event.get("action"), event.get("at")
                        if (not isinstance(previous_state, str) or previous_state not in allowed_states
                                or not isinstance(next_state, str) or next_state not in allowed_states
                                or not isinstance(note, str) or len(note) > 500
                                or not isinstance(action, str) or not 1 <= len(action) <= 80
                                or not isinstance(timestamp, str) or not 1 <= len(timestamp) <= 40):
                            return self._json(400, {"error": "Événement de revue invalide."})
                        refs = candidate.get("source_refs", [])
                        if (not isinstance(refs, list) or len(refs) > 3
                                or any(not isinstance(value, str) or not 1 <= len(value) <= 64 for value in refs)):
                            return self._json(400, {"error": "Références de lecture invalides."})
                        query = payload.get("query", "")
                        if not isinstance(query, str) or len(query) > 240:
                            return self._json(400, {"error": "Sujet de recherche invalide."})
                        record = {
                            "schema": "ORION-HUMAN-PREMISE-REVIEW-EVENT-V1",
                            "recorded_at": timestamp, "query": query,
                            "candidate": {
                                "claim_id": claim_id, "claim": claim, "premise_index": index,
                                "premise": premise, "kind": kind,
                                "model_evidence_status": model_status, "source_refs": refs,
                            },
                            "decision": {"from": previous_state, "to": next_state, "action": action, "note": note},
                            "human_annotation_only": True, "core_validation_changed": False,
                            "evidence_status_unchanged": True, "source_refs_are_reading_hints_not_proof": True,
                        }
                        encoded = (json.dumps(record, ensure_ascii=False, sort_keys=True, indent=2) + "\n").encode("utf-8")
                        safe_stamp = "".join(char for char in timestamp if char.isalnum())[:24] or "untimed"
                        file_name = f"premise-review-{claim_id}-{index}-{safe_stamp}.json"
                        try:
                            stored = owner.runtime.invoke_service(
                                "knowledge", "archive_bytes", file_name, encoded,
                                category="research", provenance="human_review_annotation",
                            )
                            return self._json(200, {
                                "stored": True, "category": "KNOWLEDGE/Research",
                                "file_name": stored.get("file_name"), "sha256": stored.get("sha256"),
                                "duplicate": bool(stored.get("duplicate")),
                                "message": "Décision archivée dans KNOWLEDGE. Annotation humaine uniquement; aucun verdict CORE modifié.",
                            })
                        except (ValueError, OSError) as error:
                            return self._json(400, {"error": str(error)[:240]})
                        except Exception:
                            return self._json(503, {"error": "Archivage de la décision indisponible."})
                    if self.path == "/api/research/answer":
                        query = payload.get("query")
                        if not isinstance(query, str) or not 2 <= len(query) <= 240 or any(ord(char) < 32 for char in query):
                            return self._json(400, {"error": "Sujet de recherche invalide."})
                        try:
                            result = owner.runtime.invoke_service(
                                "research", "answer", query, include_review=True
                            )
                            if isinstance(result, dict):
                                return self._json(200, result)
                            return self._json(200, {
                                "answer": str(result), "review_status": "not_verified",
                                "risk_review": {
                                    "status": "not_verified", "highest_risk": "unknown",
                                    "counts": {}, "items": [], "conclusion_gate": "not_verified",
                                    "calibrated": False,
                                },
                                "overall_assessment": None, "truth_verified": False,
                            })
                        except ValueError as error:
                            return self._json(400, {"error": str(error)[:240]})
                        except Exception:
                            return self._json(503, {"error": "Synthèse et audit CORE indisponibles."})
                    if self.path == "/api/research/prepare":
                        query = payload.get("query")
                        if not isinstance(query, str) or not 2 <= len(query) <= 240 or any(ord(char) < 32 for char in query):
                            return self._json(400, {"error": "Sujet de recherche invalide."})
                        try:
                            result = owner.runtime.invoke_service("research", "prepare_dossier", query)
                            return self._json(200, result)
                        except ValueError as error:
                            return self._json(400, {"error": str(error)[:240]})
                        except Exception:
                            return self._json(503, {"error": "Préparation du dossier indisponible."})
                    if self.path == "/api/research/confirm":
                        if not isinstance(payload.get("confirm"), bool):
                            return self._json(400, {"error": "Confirmation explicite requise."})
                        try:
                            result = owner.runtime.invoke_service("research", "confirm_dossier", payload["confirm"])
                            return self._json(200, result)
                        except Exception:
                            return self._json(503, {"error": "Confirmation du dossier indisponible."})
                    if self.path == "/api/kiwix/auto-acquire":
                        if payload.get("confirm") is not True:
                            return self._json(400, {"error": "Autorisation globale explicite requise."})
                        query = payload.get("query", "")
                        if not isinstance(query, str) or len(query) > 120:
                            return self._json(400, {"error": "Sujet de sélection invalide."})
                        try:
                            result = owner.runtime.invoke_service("knowledge", "kiwix_auto_acquire", query=query)
                            return self._json(200, result)
                        except PermissionError as error:
                            return self._json(403, {"error": str(error)[:240]})
                        except (ValueError, OSError) as error:
                            return self._json(400, {"error": str(error)[:240]})
                        except Exception:
                            return self._json(503, {"error": "Sélection/acquisition Kiwix indisponible."})
                    if self.path == "/api/kiwix/download":
                        if payload.get("confirm") is not True:
                            return self._json(400, {"error": "Confirmation explicite requise avant téléchargement."})
                        entry = payload.get("entry")
                        if not isinstance(entry, dict) or not isinstance(entry.get("download_url"), str):
                            return self._json(400, {"error": "Entrée de catalogue Kiwix invalide."})
                        try:
                            result = owner.runtime.invoke_service(
                                "knowledge", "kiwix_download", entry, user_approved=True,
                                confirmed_size_bytes=payload.get("confirmed_size_bytes")
                            )
                            return self._json(200, result)
                        except PermissionError as error:
                            if getattr(error, "size_bytes", None) is not None:
                                return self._json(409, {
                                    "confirmation_required": True,
                                    "size_bytes": int(error.size_bytes),
                                    "message": str(error)[:240],
                                })
                            return self._json(403, {"error": str(error)[:240]})
                        except (ValueError, OSError) as error:
                            return self._json(400, {"error": str(error)[:240]})
                        except Exception:
                            return self._json(503, {"error": "Acquisition Kiwix indisponible."})
                    if self.path == "/api/kiwix/open":
                        if payload.get("confirm") is not True:
                            return self._json(400, {"error": "Confirmation explicite requise pour ouvrir le lecteur local."})
                        digest = payload.get("sha256")
                        if not isinstance(digest, str) or len(digest) != 64:
                            return self._json(400, {"error": "Empreinte SHA-256 invalide."})
                        try:
                            result = owner.runtime.invoke_service("knowledge", "kiwix_open", digest)
                            return self._json(200, result)
                        except FileNotFoundError as error:
                            return self._json(503, {"error": str(error)[:240]})
                        except PermissionError as error:
                            return self._json(403, {"error": str(error)[:240]})
                        except (ValueError, OSError) as error:
                            return self._json(400, {"error": str(error)[:240]})
                        except Exception:
                            return self._json(503, {"error": "Lecteur Kiwix indisponible."})
                    if self.path == "/api/memory/recover":
                        if payload.get("confirm") is not True:
                            return self._json(400, {"error": "Confirmation explicite requise."})
                        try:
                            return self._json(200, owner.runtime.recover_memory())
                        except Exception:
                            return self._json(503, {"error": "Récupération mémoire impossible; les données ont été conservées."})
                    if self.path.startswith("/api/automations/"):
                        if payload.get("confirm") is not True:
                            return self._json(400, {"error": "Confirmation explicite requise."})
                        action = self.path.rsplit("/", 1)[-1]
                        store = owner.runtime.skills.automation
                        if action == "create":
                            skill_id = payload.get("skill_id")
                            interval = payload.get("interval_minutes")
                            if (skill_id not in {"device.status", "model.status"} or
                                not isinstance(interval, int) or isinstance(interval, bool)):
                                return self._json(400, {"error": "Routine ou intervalle invalide."})
                            try:
                                rule = store.create(skill_id, interval)
                            except (ValueError, RuntimeError):
                                return self._json(400, {"error": "Création de routine refusée."})
                            return self._json(201, {"id": rule.rule_id, "skill_id": rule.skill_id,
                                "interval_minutes": rule.interval_minutes, "enabled": rule.enabled,
                                "execution_mode": "manual"})
                        rule_id = payload.get("rule_id")
                        if action != "run" and (not isinstance(rule_id, str) or
                            len(rule_id) != 32 or any(ch not in "0123456789abcdef" for ch in rule_id)):
                            return self._json(400, {"error": "Identifiant de routine invalide."})
                        if action == "enable":
                            changed = store.set_enabled(rule_id, True)
                        elif action == "disable":
                            changed = store.set_enabled(rule_id, False)
                        elif action == "delete":
                            changed = store.delete(rule_id)
                        elif action == "run":
                            runs = owner.runtime.run_due_automations()
                            return self._json(200, {"runs": [
                                {"id": item.rule_id, "status": item.status, "message": item.message}
                                for item in runs
                            ], "execution_mode": "manual"})
                        else:
                            return self._json(404, {"error": "Action d'automatisation inconnue."})
                        return self._json(200 if changed else 404, {"updated": changed})
                    if self.path == "/api/document/save":
                        selected = payload.get("chunk_ids")
                        if payload.get("confirm") is not True:
                            return self._json(400, {"error": "Sélection explicite requise."})
                        if (not isinstance(selected, list) or not 1 <= len(selected) <= 40 or
                            any(not isinstance(item, str) or len(item) != 32 or
                                any(ch not in "0123456789abcdef" for ch in item) for item in selected)):
                            return self._json(400, {"error": "Sélection d'extraits invalide."})
                        document_token = payload.get("document_token")
                        if not isinstance(document_token, str) or not 20 <= len(document_token) <= 64:
                            return self._json(400, {"error": "Jeton de document invalide."})
                        with owner._document_lock:
                            saved = owner.runtime.save_document_chunks(selected, document_token=document_token)
                        if saved < 1:
                            return self._json(409, {"error": "Jeton expiré ou aucun extrait valide sélectionné."})
                        return self._json(200, {"saved": saved})
                    if self.path.startswith("/api/skills/"):
                        action = self.path.rsplit("/", 1)[-1]
                        skill_id = payload.get("skill_id")
                        if payload.get("confirm") is not True:
                            return self._json(400, {"error": "Confirmation explicite requise."})
                        if not isinstance(skill_id, str) or not 1 <= len(skill_id) <= 80:
                            return self._json(400, {"error": "Identifiant de compétence invalide."})
                        catalog = {item["id"]: item for item in owner.runtime.skill_catalog()}
                        skill = catalog.get(skill_id)
                        if skill is None:
                            return self._json(404, {"error": "Compétence inconnue."})
                        if action == "grant":
                            if not skill["available"]:
                                return self._json(409, {"error": "Adaptateur ou permission de plateforme indisponible."})
                            owner.runtime.skills.grant_skill(skill_id)
                        elif action == "revoke":
                            owner.runtime.skills.revoke_skill(skill_id)
                        elif action in {"enable", "disable"}:
                            owner.runtime.skills.set_skill_enabled(skill_id, action == "enable")
                        else:
                            return self._json(404, {"error": "Action de compétence inconnue."})
                        return self._json(200, {"status": "updated", "skill_id": skill_id})
                    if self.path == "/api/voice/enable":
                        enabled = payload.get("enabled")
                        if not isinstance(enabled, bool):
                            return self._json(400, {"error": "État du microphone invalide."})
                        owner.runtime.invoke_service("voice", "enable_microphone", enabled)
                        return self._json(200, {"enabled": enabled})
                    if self.path == "/api/voice/listen":
                        language = payload.get("language", "auto")
                        if language not in {"auto", "fr", "en"}:
                            return self._json(400, {"error": "Langue de reconnaissance invalide."})
                        try:
                            transcript = owner.runtime.invoke_service("voice", "listen_once", language=language)
                            return self._json(200, {
                                "transcript": str(transcript)[:4_000],
                                "requested_language": language,
                            })
                        except PermissionError:
                            return self._json(403, {"error": "Activez explicitement le microphone avant l’écoute."})
                        except RuntimeError:
                            return self._json(409, {"error": "La version de Termux:API ne permet pas de forcer la langue; utilisez auto ou configurez Android."})
                        except Exception:
                            return self._json(503, {"error": "Reconnaissance vocale indisponible."})
                    spoken = payload.get("text")
                    agent_id = payload.get("agent_id", "orion")
                    language = payload.get("language", "fr")
                    if (not isinstance(spoken, str) or not spoken.strip() or len(spoken) > 1_200
                        or not isinstance(agent_id, str) or len(agent_id) > 64
                        or not isinstance(language, str) or language not in {"fr", "en"}):
                        return self._json(400, {"error": "Paramètres vocaux invalides."})
                    try:
                        result = owner.runtime.invoke_service("voice", "speak_as_agent", agent_id, spoken, language=language)
                        return self._json(200, {"spoken": bool(result), "agent_id": agent_id, "language": language})
                    except ValueError:
                        return self._json(400, {"error": "Agent vocal inconnu."})
                    except Exception:
                        return self._json(503, {"error": "Synthèse vocale indisponible."})
                if self.path == "/api/translate":
                    if self.headers.get("Content-Type", "").split(";")[0].strip().lower() != "application/json":
                        return self._json(415, {"error": "JSON requis."})
                    try:
                        length = int(self.headers.get("Content-Length", "0"))
                        if not 1 <= length <= MAX_TRANSLATION_BODY:
                            return self._json(413, {"error": "Requête de traduction trop volumineuse."})
                        payload = json.loads(self.rfile.read(length).decode("utf-8"))
                        text = payload.get("text") if isinstance(payload, dict) else None
                        source = payload.get("source") if isinstance(payload, dict) else None
                        target = payload.get("target") if isinstance(payload, dict) else None
                        if not isinstance(text, str) or not text.strip() or len(text) > 10_000 or (source, target) not in {("fr", "en"), ("en", "fr")}:
                            raise ValueError()
                    except (TypeError, ValueError, UnicodeDecodeError, json.JSONDecodeError):
                        return self._json(400, {"error": "Paramètres de traduction invalides."})
                    try:
                        with owner._chat_lock:
                            result = owner.runtime.translate(text, source, target)
                        quality = getattr(getattr(result, "quality", None), "value", "unknown")
                        return self._json(200, {"text": str(getattr(result, "text", ""))[:20_000], "quality": quality, "coverage": float(getattr(result, "coverage", 0.0)), "warnings": list(getattr(result, "warnings", ()))[:5]})
                    except Exception:
                        return self._json(503, {"error": "Traduction locale indisponible."})
                if self.path != "/api/chat":
                    return self._json(404, {"error": "Introuvable."})
                if self.headers.get("Content-Type", "").split(";")[0].strip().lower() != "application/json":
                    return self._json(415, {"error": "JSON requis."})
                try:
                    length = int(self.headers.get("Content-Length", "0"))
                except ValueError:
                    return self._json(400, {"error": "Longueur invalide."})
                if not 1 <= length <= MAX_BODY:
                    return self._json(413, {"error": "Message trop volumineux."})
                try:
                    payload = json.loads(self.rfile.read(length).decode("utf-8"))
                    message = payload.get("message") if isinstance(payload, dict) else None
                    if not isinstance(message, str) or not message.strip() or len(message) > MAX_MESSAGE:
                        raise ValueError()
                except (UnicodeDecodeError, json.JSONDecodeError, ValueError, AttributeError):
                    return self._json(400, {"error": "Message invalide."})
                try:
                    with owner._chat_lock:
                        reply = owner.runtime.respond(message.strip())
                except Exception:
                    return self._json(503, {"error": "Traitement ORION indisponible."})
                return self._json(200, {"reply": str(reply)[:12_000]})

        server = Server((self.host, self.port), Handler)
        actual_port = server.server_address[1]
        self.port = actual_port
        thread = threading.Thread(target=server.serve_forever, name="orion-web-console", daemon=True)
        self._server = server
        self._thread = thread
        try:
            thread.start()
        except BaseException:
            # Thread.start() can fail after the listening socket has been bound.
            # Release that socket and restore the stopped state so a later start
            # does not fail with a misleading address-in-use error.
            self._server = None
            self._thread = None
            server.server_close()
            raise
        url = f"http://127.0.0.1:{actual_port}/"
        if open_browser:
            try:
                opener = shutil.which("termux-open-url")
                if opener:
                    try:
                        subprocess.Popen([opener, url], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                    except OSError:
                        webbrowser.open(url)
                else:
                    webbrowser.open(url)
            except Exception:
                # Browser integration is optional; it must not turn a healthy
                # local listener into a failed start operation.
                pass
        return url

    def stop(self):
        """Serialize listener shutdown against concurrent lifecycle operations."""
        with self._lifecycle_lock:
            self._stop_locked()

    def _stop_locked(self):
        # Keep the instance marked as running until the socket is closed, so a
        # concurrent start cannot race a still-shutting-down listener.
        server = self._server
        thread = self._thread
        try:
            if server is not None:
                acquired_slots = 0
                try:
                    # Stop accepting new requests first, then allow in-flight
                    # work to finish for a bounded grace period. The semaphore
                    # tracks accepted handler threads without relying on private
                    # ThreadingHTTPServer internals.
                    server.shutdown()
                    deadline = time.monotonic() + MAX_REQUEST_DRAIN_SECONDS
                    while acquired_slots < server.request_capacity:
                        remaining = deadline - time.monotonic()
                        if remaining <= 0:
                            break
                        if server.request_slots.acquire(timeout=min(0.1, remaining)):
                            acquired_slots += 1
                finally:
                    for _ in range(acquired_slots):
                        server.request_slots.release()
                    server.server_close()
        finally:
            if thread is not None:
                thread.join(timeout=3)
            self._server = None
            self._thread = None
