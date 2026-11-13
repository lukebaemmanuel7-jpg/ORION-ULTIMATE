#include <jni.h>
#include <android/log.h>
#include <llama.h>
#include <string>
#include <vector>
#include <mutex>
#include <algorithm>
#include <cstring>
#include <atomic>
#include <chrono>
#include <cstdint>
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR,"ORION_LLAMA",__VA_ARGS__)
static std::mutex lock_runtime;
static llama_model *model=nullptr;
static llama_context *ctx=nullptr;
static llama_sampler *sampler=nullptr;
static bool backend_ready=false;
static std::string last_error;
static std::string last_generation_diagnostic = "Aucune génération locale effectuée.";
static std::atomic<int64_t> generation_deadline_ns{0};

static int64_t monotonic_now_ns() {
 return std::chrono::duration_cast<std::chrono::nanoseconds>(
  std::chrono::steady_clock::now().time_since_epoch()).count();
}
static bool generation_abort_callback(void *) {
 const int64_t deadline=generation_deadline_ns.load(std::memory_order_relaxed);
 return deadline>0 && monotonic_now_ns()>=deadline;
}
static bool generation_timed_out() {
 const int64_t deadline=generation_deadline_ns.load(std::memory_order_relaxed);
 return deadline>0 && monotonic_now_ns()>=deadline;
}
struct GenerationDeadlineGuard {
 GenerationDeadlineGuard() {
  generation_deadline_ns.store(monotonic_now_ns()+90LL*1000LL*1000LL*1000LL,
                                std::memory_order_relaxed);
 }
 ~GenerationDeadlineGuard() {
  generation_deadline_ns.store(0,std::memory_order_relaxed);
 }
};
static void release_model(){ if(sampler){llama_sampler_free(sampler);sampler=nullptr;} if(ctx){llama_free(ctx);ctx=nullptr;} if(model){llama_model_free(model);model=nullptr;} }
extern "C" JNIEXPORT jboolean JNICALL Java_com_orion_assistant_core_LlamaCppBridge_nativeLoad(JNIEnv *env,jobject,jstring jpath,jint contextSize){
 const char *path=env->GetStringUTFChars(jpath,nullptr);
 std::lock_guard<std::mutex> guard(lock_runtime);
 // Toutes les lectures/écritures de last_error et l'état du modèle partagent le même verrou.
 last_error.clear();
 if(!path){last_error="Impossible de lire le chemin du modèle.";return JNI_FALSE;}
 try {
  if(!backend_ready){llama_backend_init();backend_ready=true;}
  release_model(); auto mp=llama_model_default_params(); mp.use_mmap=true;
  model=llama_model_load_from_file(path,mp); env->ReleaseStringUTFChars(jpath,path); path=nullptr;
  if(!model){last_error="llama.cpp n'a pas pu ouvrir le GGUF. Vérifie le fichier, son format et la mémoire disponible.";return JNI_FALSE;}
  auto cp=llama_context_default_params(); cp.n_ctx=(uint32_t)std::clamp((int)contextSize,384,512); cp.n_batch=256; cp.n_ubatch=128; cp.n_threads=3; cp.n_threads_batch=4; cp.abort_callback=generation_abort_callback; cp.abort_callback_data=nullptr;
  ctx=llama_init_from_model(model,cp); if(!ctx){last_error="La création du contexte local (384 à 512 tokens) a échoué ; mémoire insuffisante possible.";release_model();return JNI_FALSE;}
  auto samplerParams=llama_sampler_chain_default_params();
sampler=llama_sampler_chain_init(samplerParams);
if(!sampler){last_error="Impossible d'initialiser la chaîne de génération ORION.";release_model();return JNI_FALSE;}
// Échantillonnage modéré et pénalité de répétition pour les petits modèles.
auto addSampler=[&](llama_sampler *stage)->bool {
 if(!stage)return false;
 llama_sampler_chain_add(sampler,stage);
 return true;
};
if(!addSampler(llama_sampler_init_penalties(64,1.10f,0.0f,0.0f)) ||
   !addSampler(llama_sampler_init_top_k(40)) ||
   !addSampler(llama_sampler_init_top_p(0.90f,1)) ||
   !addSampler(llama_sampler_init_temp(0.72f)) ||
   !addSampler(llama_sampler_init_dist((uint32_t)monotonic_now_ns()))) {
 last_error="Impossible d'initialiser toutes les étapes d'échantillonnage du moteur ORION.";
 release_model();
 return JNI_FALSE;
}
  return JNI_TRUE;
 } catch(...) { if(path)env->ReleaseStringUTFChars(jpath,path); last_error="Erreur native inattendue pendant le chargement GGUF."; release_model(); LOGE("GGUF load failed"); return JNI_FALSE; }
}
extern "C" JNIEXPORT jstring JNICALL Java_com_orion_assistant_core_LlamaCppBridge_nativeLastGenerationDiagnostic(JNIEnv *env,jobject){
 std::lock_guard<std::mutex> guard(lock_runtime);
 return env->NewStringUTF(last_generation_diagnostic.c_str());
}
extern "C" JNIEXPORT jstring JNICALL Java_com_orion_assistant_core_LlamaCppBridge_nativeLastError(JNIEnv *env,jobject){
 std::lock_guard<std::mutex> guard(lock_runtime);
 return env->NewStringUTF(last_error.c_str());
}
extern "C" JNIEXPORT jstring JNICALL Java_com_orion_assistant_core_LlamaCppBridge_nativeGenerate(JNIEnv *env,jobject,jstring jprompt,jint maxTokens){
 const char *raw=env->GetStringUTFChars(jprompt,nullptr);
 if(!raw)return env->NewStringUTF("Prompt indisponible.");
 std::string prompt;
 try { prompt.assign(raw); }
 catch(...) { env->ReleaseStringUTFChars(jprompt,raw); return env->NewStringUTF("Mémoire insuffisante pour préparer le prompt."); }
 env->ReleaseStringUTFChars(jprompt,raw);
 std::lock_guard<std::mutex> guard(lock_runtime);
 const auto started=std::chrono::steady_clock::now();
 std::string phase="initialisation";
 int prompt_tokens=0, output_tokens=0;
 long long tokenization_ms=0, prefill_ms=0, generation_ms=0;
 auto phase_started=started;
 auto fail=[&](const std::string &message)->jstring {
  const auto now=std::chrono::steady_clock::now();
  const auto elapsed=std::chrono::duration_cast<std::chrono::milliseconds>(now-started).count();
  const auto phase_ms=std::chrono::duration_cast<std::chrono::milliseconds>(now-phase_started).count();
  if(phase=="génération") generation_ms=phase_ms;
  else if(phase=="préremplissage") prefill_ms=phase_ms;
  last_generation_diagnostic="phase="+phase+", phase_ms="+std::to_string(phase_ms)+
   ", prompt_tokens="+std::to_string(prompt_tokens)+", output_tokens="+std::to_string(output_tokens)+
   ", tokenization_ms="+std::to_string(tokenization_ms)+", prefill_ms="+std::to_string(prefill_ms)+
   ", generation_ms="+std::to_string(generation_ms)+", total_ms="+std::to_string(elapsed)+", résultat=échec";
  return env->NewStringUTF(message.c_str());
 };
 try {
  if(!model||!ctx||!sampler)return fail("ERREUR ORION: aucun modèle chargé.");
  if(prompt.empty()||prompt.size()>=20000)return fail("ERREUR ORION: prompt trop long ou invalide.");
  phase="tokenisation";
  phase_started=std::chrono::steady_clock::now();
  const auto *vocab=llama_model_get_vocab(model);
  int needed=-llama_tokenize(vocab,prompt.c_str(),(int)prompt.size(),nullptr,0,true,true);
  if(needed<=0||needed>4096)return fail("ERREUR ORION: prompt trop long ou invalide.");
  std::vector<llama_token> tokens((size_t)needed);
  int count=llama_tokenize(vocab,prompt.c_str(),(int)prompt.size(),tokens.data(),needed,true,true);
  if(count<=0||count>needed)return fail("ERREUR ORION: erreur de tokenisation.");
  tokenization_ms=std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now()-phase_started).count();
  prompt_tokens=count;
  tokens.resize((size_t)count);
  const int contextLimit=(int)llama_n_ctx(ctx);
  const int outputLimit=std::clamp((int)maxTokens,1,128);
  // Réserver de la place pour la réponse : le contexte est petit sur les téléphones.
  if((int)tokens.size()>contextLimit-outputLimit-1)
   return fail("ERREUR ORION: prompt trop long. Réduis l'historique ou la question.");
  llama_memory_clear(llama_get_memory(ctx));
  llama_sampler_reset(sampler);
  // Le callback CPU de llama.cpp peut interrompre un graphe de calcul trop long.
  GenerationDeadlineGuard deadlineGuard;
  // Décoder le prompt en un seul batch : llama_batch_get_one() repart de la
  // position 0 à chaque appel. Le découpage en plusieurs batches sans positions
  // absolues écrasait les tokens précédents dans le cache KV et pouvait empêcher
  // Qwen de produire une réponse cohérente.
  phase="préremplissage";
  phase_started=std::chrono::steady_clock::now();
  auto promptBatch=llama_batch_get_one(tokens.data(),(int)tokens.size());
  const auto prefill_started=std::chrono::steady_clock::now();
  const int prefill_result=llama_decode(ctx,promptBatch);
  prefill_ms=std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now()-prefill_started).count();
  if(prefill_result!=0) {
   if(generation_timed_out()) return fail("ERREUR ORION: délai maximal de 90 secondes dépassé pendant le traitement du prompt. Réessaie avec une question plus courte ou un modèle plus léger.");
   return fail("ERREUR ORION: llama.cpp a échoué pendant le traitement du prompt.");
  }
  phase="génération";
  phase_started=std::chrono::steady_clock::now();
  const auto generation_started=phase_started;
  std::string answer;
  for(int i=0;i<outputLimit;++i){
   llama_token token=llama_sampler_sample(sampler,ctx,-1);
   output_tokens++;
   if(llama_vocab_is_eog(vocab,token))break;
   char piece[2048];
   int n=llama_token_to_piece(vocab,token,piece,sizeof(piece),0,true);
   if(n>0)answer.append(piece,(size_t)n);
   if(i+1<outputLimit) {
    // Batch explicite : position absolue après le prompt et tous les tokens déjà générés.
    // llama_batch_get_one() est réservé au préremplissage ; ici on renseigne la position
    // afin d'éviter toute ambiguïté sur la progression du cache KV.
    llama_batch next=llama_batch_init(1,0,1);
    if(!next.token || !next.pos || !next.n_seq_id || !next.seq_id || !next.logits) {
     llama_batch_free(next);
     return fail("ERREUR ORION: mémoire insuffisante pour préparer le token suivant.");
    }
    next.n_tokens=1;
    next.token[0]=token;
    next.pos[0]=(llama_pos)tokens.size()+i;
    next.n_seq_id[0]=1;
    next.seq_id[0][0]=0;
    next.logits[0]=1;
    const int decode_result=llama_decode(ctx,next);
    llama_batch_free(next);
    if(decode_result!=0) {
     if(generation_timed_out()) return fail("ERREUR ORION: délai maximal de 90 secondes dépassé pendant la génération. Le calcul a été interrompu. Réessaie avec une demande plus courte.");
     return fail("ERREUR ORION: échec du décodage pendant la génération.");
    }
   }
  }
  generation_ms=std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now()-generation_started).count();
  const auto total_ms=std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now()-started).count();
  last_generation_diagnostic="phase=terminée, prompt_tokens="+std::to_string(prompt_tokens)+", output_tokens="+std::to_string(output_tokens)+", tokenization_ms="+std::to_string(tokenization_ms)+", prefill_ms="+std::to_string(prefill_ms)+", generation_ms="+std::to_string(generation_ms)+", total_ms="+std::to_string(total_ms)+", résultat=succès";
  return env->NewStringUTF(answer.c_str());
 } catch(...) { LOGE("GGUF generation failed"); return fail("ERREUR ORION: erreur native pendant la génération."); }
}
extern "C" JNIEXPORT void JNICALL Java_com_orion_assistant_core_LlamaCppBridge_nativeUnload(JNIEnv *,jobject){std::lock_guard<std::mutex> guard(lock_runtime);release_model();}
