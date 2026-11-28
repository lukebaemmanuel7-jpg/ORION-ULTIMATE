(()=>{
"use strict";
const $=id=>document.getElementById(id);
let token=sessionStorage.getItem("orion_token")||"",voiceEnabled=false;
const api=async(path,data={},method="POST")=>{
 const headers={...(method==="POST"?{"Content-Type":"application/json"}:{}),...(token?{Authorization:"Bearer "+token}:{})};
 const response=await fetch("/api"+path,{method,headers,...(method==="POST"?{body:JSON.stringify(data)}:{})});
 let payload={};try{payload=await response.json()}catch{}
 if(!response.ok)throw Error(payload.error||"Erreur API ("+response.status+")");
 return payload;
};
const toast=message=>{$("toast").textContent=message;$("toast").classList.add("show");setTimeout(()=>$("toast").classList.remove("show"),2800)};
const escapeHtml=value=>String(value??"").replace(/[&<>"']/g,char=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[char]));
function auth(){
 $("login").hidden=!!token;$("app").hidden=!token;
 if(token){$("statusText").textContent="Session locale";$("lamp").style.background="#45d483";refreshAll().catch(error=>toast(error.message));loadHistory().catch(error=>toast(error.message))}
 else{$("statusText").textContent="Déconnecté";$("lamp").style.background="#e7a34b"}
}
async function login(event){
 event.preventDefault();$("loginError").textContent="";
 try{const result=await api("/auth/login",{username:$("username").value,password:$("password").value});token=result.access_token;sessionStorage.setItem("orion_token",token);$("password").value="";auth()}
 catch(error){$("loginError").textContent=error.message}
}
$("loginForm").addEventListener("submit",login);
$("clearChat").onclick=async()=>{if(!confirm("Effacer tout l’historique chiffré de ce compte ORION ?"))return;try{await api("/chat/clear",{});$("messages").replaceChildren();addMessage("Historique effacé.","assistant");toast("Historique effacé")}catch(error){toast(error.message)}};
$("logout").onclick=async()=>{try{await api("/auth/logout")}catch{}token="";sessionStorage.removeItem("orion_token");$("messages").replaceChildren();auth()};
document.querySelectorAll("[data-tab]").forEach(button=>button.onclick=()=>{
 document.querySelectorAll("[data-tab]").forEach(item=>item.classList.toggle("active",item===button));
 document.querySelectorAll(".view").forEach(view=>view.hidden=view.id!=="tab-"+button.dataset.tab);
 if(button.dataset.tab==="memory")loadMemories();
 if(button.dataset.tab==="knowledge")loadKnowledge();
 if(button.dataset.tab==="docs")loadDocs();
 if(button.dataset.tab==="tasks")loadTasks();
});
async function loadHistory(){
 const result=await api("/chat/history",{});$("messages").replaceChildren();
 (result.messages||[]).forEach(item=>addMessage(item.content,item.role==="user"?"user":"assistant"));
 if(!(result.messages||[]).length)addMessage("Bonjour. Je suis ORION. Comment puis-je t'aider ?","assistant");
}
function addMessage(message,who){
 const node=document.createElement("div");node.className="bubble "+who;node.textContent=message;
 $("messages").append(node);$("messages").scrollTop=$("messages").scrollHeight;return node;
}
async function send(){
 const message=$("message").value.trim();if(!message)return;
 $("message").value="";addMessage(message,"user");const pending=addMessage("ORION réfléchit…","assistant");$("send").disabled=true;
 try{
  const result=await api("/chat",{message});pending.textContent=result.reply||"Réponse vide";
  if(voiceEnabled&&"speechSynthesis"in window){speechSynthesis.cancel();const utterance=new SpeechSynthesisUtterance(result.reply||"");utterance.lang="fr-FR";speechSynthesis.speak(utterance)}
  if(result.memory_saved)toast("Information enregistrée en mémoire");
 }catch(error){pending.textContent=error.message}
 finally{$("send").disabled=false}
}
$("send").onclick=send;
async function loadChatHistory(){
 const result=await api("/chat/history",{});
 $("messages").replaceChildren();
 (result.messages||[]).forEach(message=>{
  if(message&&typeof message.content==="string"&&["user","assistant"].includes(message.role))addMessage(message.content,message.role);
 });
 if(!$("messages").children.length)addMessage("Bonjour. Je suis ORION. Comment puis-je t'aider ?","assistant");
}
$("clearHistory").onclick=async()=>{
 if(!confirm("Effacer l'historique conversationnel enregistré par ORION ?"))return;
 try{await api("/chat/clear",{});$("messages").replaceChildren();addMessage("Historique effacé. Je suis prêt à reprendre.","assistant");toast("Historique effacé")}
 catch(error){toast(error.message)}
};
$("message").addEventListener("keydown",event=>{if(event.key==="Enter"&&!event.shiftKey){event.preventDefault();send()}});
$("mic").onclick=()=>{
 const Recognition=window.SpeechRecognition||window.webkitSpeechRecognition;
 if(!Recognition){toast("Dictée vocale non prise en charge par ce navigateur.");return}
 const recognition=new Recognition();recognition.lang="fr-FR";recognition.interimResults=false;
 recognition.onresult=event=>{$("message").value=event.results[0][0].transcript};
 recognition.onerror=()=>toast("Reconnaissance vocale indisponible ou permission refusée.");
 try{recognition.start()}catch{toast("La reconnaissance vocale est déjà active.")}
};
$("voice").onclick=()=>{voiceEnabled=!voiceEnabled;$("voice").textContent=voiceEnabled?"🔊":"🔈";toast(voiceEnabled?"Lecture vocale activée":"Lecture vocale coupée")};
function card(container,title,body){
 const node=document.createElement("article");node.className="card";
 const heading=document.createElement("b");heading.textContent=title;
 const paragraph=document.createElement("p");paragraph.textContent=body;
 node.append(heading,paragraph);$(container).append(node);return node;
}
async function loadMemories(query=""){
 const result=query?await api("/memory/search",{query,limit:30}):await api("/memory/list",{limit:50});
 $("memoryResults").replaceChildren();
 (result.results||result.memories||[]).forEach(memory=>{
  const node=card("memoryResults",memory.title||"Souvenir",memory.content||"");
  const meta=document.createElement("small");meta.textContent=memory.category||"";
  const button=document.createElement("button");button.textContent="Supprimer";
  button.onclick=async()=>{try{await api("/memory/delete",{id:memory.id});await loadMemories(query)}catch(error){toast(error.message)}};
  node.append(meta,button);
 });
}
$("memoryForm").onsubmit=async event=>{
 event.preventDefault();
 try{await api("/memory/save",{content:$("memoryText").value,title:$("memoryTitle").value,category:"general",source:"interface"});$("memoryText").value="";$("memoryTitle").value="";toast("Souvenir enregistré");loadMemories()}
 catch(error){toast(error.message)}
};
$("memorySearch").onclick=()=>loadMemories($("memoryQuery").value);
$("memoryRefresh").onclick=()=>loadMemories();
async function loadDocs(query=""){
 const result=query?await api("/documents/search",{query,limit:30}):await api("/documents/list",{});
 $("docResults").replaceChildren();
 (result.results||result.documents||[]).forEach(document=>{
  const node=card("docResults",document.nom||"Document",document.contenu||((document.format||"")+" • "+(document.nombre_passages??"")+" passages"));
  const remove=document.createElement("button");remove.textContent="Supprimer";
  remove.onclick=async()=>{if(!confirm("Supprimer la copie ORION ? Le fichier source sera conservé."))return;try{await api("/documents/delete",{id:document.id||document.document_id});await loadDocs(query)}catch(error){toast(error.message)}};
  node.append(remove);
 });
}
$("docSearch").onclick=()=>loadDocs($("docQuery").value);
$("docRefresh").onclick=()=>loadDocs();
$("importForm").onsubmit=async event=>{
 event.preventDefault();try{await api("/documents/import",{path:$("docPath").value});toast("Document importé");loadDocs()}
 catch(error){toast(error.message)}
};
$("uploadForm").onsubmit=async event=>{
 event.preventDefault();const file=$("docFile").files[0];if(!file)return;
 if(file.size>20*1024*1024){toast("Fichier trop volumineux : maximum 20 Mo.");return}
 try{
  const bytes=new Uint8Array(await file.arrayBuffer());let binary="";
  for(let offset=0;offset<bytes.length;offset+=0x8000)binary+=String.fromCharCode(...bytes.subarray(offset,offset+0x8000));
  const encoded=btoa(binary);
  await api("/documents/upload",{filename:file.name,content_base64:encoded});
  $("docFile").value="";toast("Document importé");loadDocs();
 }catch(error){toast(error.message)}
};
function webResult(item){
 const node=document.createElement("article");node.className="card";
 const safeUrl=(()=>{try{const parsed=new URL(item.url);return ["http:","https:"].includes(parsed.protocol)?parsed.href:""}catch{return ""}})();
 if(!safeUrl)return null;
 const link=document.createElement("a");link.href=safeUrl;link.target="_blank";link.rel="noopener noreferrer";link.textContent=item.title||safeUrl;
 const snippet=document.createElement("p");snippet.textContent=item.snippet||"Aucun résumé fourni.";
 const save=document.createElement("button");save.textContent="Enregistrer dans les connaissances";
 save.onclick=async()=>{try{const content=[item.title||"",item.snippet||"","Source : "+safeUrl].filter(Boolean).join("\n");await api("/knowledge/save",{title:(item.title||"Référence Web").slice(0,160),content,source_url:safeUrl});toast("Référence enregistrée dans les connaissances")}catch(error){toast(error.message)}};
 node.append(link,snippet,save);return node;
}
async function loadKnowledge(query=""){
 const result=query?await api("/knowledge/search",{query,limit:50}):await api("/knowledge/list",{limit:50});
 $("knowledgeResults").replaceChildren();
 (result.results||result.knowledge||[]).forEach(item=>{
  const node=card("knowledgeResults",item.title||"Référence",item.content||"");
  const source=document.createElement("a");
  const safeSource=(()=>{try{const parsed=new URL(item.source_url);return ["http:","https:"].includes(parsed.protocol)?parsed.href:""}catch{return ""}})();
  if(safeSource){source.href=safeSource;source.target="_blank";source.rel="noopener noreferrer";source.textContent=safeSource}
  else source.textContent="Source non disponible";
  const remove=document.createElement("button");remove.textContent="Supprimer";
  remove.onclick=async()=>{if(!confirm("Supprimer cette référence de la base de connaissances ?"))return;try{await api("/knowledge/delete",{id:item.id});await loadKnowledge(query)}catch(error){toast(error.message)}};
  node.append(source,remove);
 });
}
$("knowledgeSearch").onclick=()=>loadKnowledge($("knowledgeQuery").value);
$("knowledgeRefresh").onclick=()=>loadKnowledge();

$("webForm").onsubmit=async event=>{
 event.preventDefault();$("webResults").replaceChildren();card("webResults","Recherche en cours…","");
 try{const result=await api("/web/search",{query:$("webQuery").value,limit:6});$("webResults").replaceChildren();if(!result.results.length){card("webResults","Aucun résultat","Essaie une formulation différente.");return}result.results.forEach(item=>{const node=webResult(item);if(node)$("webResults").append(node)})}
 catch(error){$("webResults").replaceChildren();card("webResults","Recherche indisponible",error.message)}
};
$("translateForm").onsubmit=async event=>{
 event.preventDefault();const output=$("translationResult");output.hidden=false;output.textContent="Traduction en cours…";
 try{const result=await api("/translate",{text:$("translateText").value,source:$("translateSource").value,target:$("translateTarget").value});output.textContent=result.translation}
 catch(error){output.textContent=error.message}
};
async function loadTasks(){
 const result=await api("/tasks/list",{limit:50});$("taskResults").replaceChildren();
 (result.tasks||[]).forEach(task=>{
  const node=card("taskResults",task.request||"Plan",JSON.stringify(task.steps||[],null,2));
  const id=task.id||task.task_id;
  if(id&&(task.steps||[]).some(step=>step.requires_approval&&step.status==="awaiting_user_approval")){
   const button=document.createElement("button");button.textContent="Approuver les étapes en attente";
   button.onclick=async()=>{if(!confirm("Confirmer l'approbation ? Aucune action externe ne sera exécutée."))return;try{await api("/tasks/confirm",{task_id:id,confirmed:true});toast("Approbation enregistrée (aucune action exécutée)");loadTasks()}catch(error){toast(error.message)}};
   node.append(button);
  }
 });
}
$("taskForm").onsubmit=async event=>{
 event.preventDefault();try{const result=await api("/tasks/plan",{request:$("taskRequest").value});$("taskRequest").value="";toast(result.message||"Plan créé");loadTasks()}
 catch(error){toast(error.message)}
};
async function refreshAll(){try{await api("/health",{},"GET");$("statusText").textContent="API prête";$("lamp").style.background="#45d483"}catch{$("statusText").textContent="API indisponible";$("lamp").style.background="#e7a34b"}}
refreshAll();auth();
})();