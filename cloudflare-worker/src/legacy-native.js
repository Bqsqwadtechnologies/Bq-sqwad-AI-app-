import { firestoreGet, firestoreSet, firestoreCreate, firestoreDelete, firestoreQuery, firestoreCommit } from "./firebase.js";
import { runProvider, callTavily } from "./providers.js";
import { COMMERCIAL_CATALOG, mergeCommercialCatalog } from "./plan-catalog-native.js";

const activeStates=new Set(["active","trialing","grace"]);
const clean=(v,n=12000)=>String(v??"").trim().slice(0,n);

const SCOPE_WORKSPACES = {
  learning: { title: "Learning Studio", job: "learning, lessons, practice, quizzes, homework help, revision and exam preparation" },
  truthguard: { title: "TruthGuard AI", job: "checking claims against evidence and sources" },
  life_mathis: { title: "Life Mathis", job: "life guidance, reflection and personal decisions" },
  companion: { title: "AI Companion", job: "companionship, supportive conversation and check-ins" },
  personal_intelligence: { title: "Personal Intelligence", job: "planning, organizing, goals and priorities" },
  data_analyst: { title: "Data Analyst", job: "analyzing datasets, spreadsheets, statistics and reports" },
  frontier_lab: { title: "Frontier Lab", job: "experiments, hypotheses, prototypes and simulations" },
  video: { title: "Video Generation", job: "generating video clips and animations" }
};

function normalizeScopeWorkspace(value) {
  const key = String(value || "").toLowerCase().replace(/[^a-z]/g, "");
  const aliases = {
    learningstudio: "learning", learning: "learning", explorer: "learning", learningstudiocapability: "learning",
    truthguard: "truthguard", truthguardai: "truthguard", truthguardcheck: "truthguard",
    lifemathis: "life_mathis", lifemathisworkspace: "life_mathis", lifematters: "life_mathis", lifemattersworkspace: "life_mathis",
    companion: "companion", aicompanion: "companion",
    personal: "personal_intelligence", personalintelligence: "personal_intelligence",
    dataanalyst: "data_analyst", dataanalysis: "data_analyst", dataanalystworkspace: "data_analyst", dataanalysisworkspace: "data_analyst",
    frontier: "frontier_lab", frontierlab: "frontier_lab",
    video: "video", videogeneration: "video", videoworkspace: "video"
  };
  return aliases[key] || null;
}

export function classifyWorkspaceScope(workspace, prompt) {
  const key = normalizeScopeWorkspace(workspace);
  if (!key) return { inScope: true };
  const text = clean(prompt, 4000).toLowerCase();
  if (!text) return { inScope: false, redirect: { workspace: "CHAT", message: "Please enter a request. Main Chat can help you choose the right workspace." } };

  const taskRedirect = () => {
    if (/\b(news|latest headlines|current events|today's events|weather forecast|what happened today)\b/.test(text)) return ["WEB_SEARCH", "Web Search"];
    if (/\b(generate|create|make|edit|render)\b.{0,30}\b(video|clip|animation)\b|\b(video|clip|animation)\b.{0,30}\b(generate|create|edit|render)\b/.test(text)) return ["VIDEO_GENERATION", "Video Generation"];
    if (/\b(dataset|spreadsheet|csv|xlsx|statistics|data analysis|analyze data|analyse data|chart|trend analysis)\b/.test(text)) return ["DATA_ANALYST", "Data Analyst"];
    if (/\b(plan my|schedule|organize|organise|prioritize|prioritise|to-do list|task list|routine|calendar plan|set goals)\b/.test(text)) return ["PERSONAL_INTELLIGENCE", "Personal Intelligence"];
    if (/\b(fact.?check|verify this claim|is it true|check this claim|misinformation|source check)\b/.test(text)) return ["TRUTHGUARD", "TruthGuard AI"];
    if (/\b(lesson|homework|exam revision|quiz me|teach me|explain this topic|study plan)\b/.test(text)) return ["LEARNING", "Learning Studio"];
    return ["CHAT", "Main Chat"];
  };

  const clearlyUnrelated = /\b(write me (a )?(love )?poem|love poem|funny poem|tell me (the )?(latest )?news|latest news|weather forecast|what is the weather|build (me )?(an? )?([a-z]+ )?app|write (me )?(an? )?email|send (an? )?email|tell me a joke|make me laugh|generate (an? )?(image|picture)|draw (me )|small talk|code (an? )?([a-z]+ )?app|create (a )?website)\b/.test(text);
  let inScope = false;
  switch (key) {
    case "learning":
      inScope = !clearlyUnrelated;
      break;
    case "truthguard":
      inScope = !clearlyUnrelated && (/\b(claim|verify|fact.?check|is it true|true or false|check whether|check if|evidence|sources|hoax|rumou?r|misinformation|debunk|reliable source|is .* true|did .* really)\b/.test(text) || (!/^(what|who|where|when|why|how|write|create|generate|make|build|explain|tell me|give me)\b/.test(text) && /\b(is|are|was|were|has|have|causes?|caused|leads? to|proves?|orbits?|contains?|shows?|claims?|reports?)\b/.test(text)));
      break;
    case "life_mathis":
      inScope = !clearlyUnrelated;
      break;
    case "companion":
      inScope = !clearlyUnrelated;
      break;
    case "personal_intelligence":
      inScope = !clearlyUnrelated && /\b(plan|planning|schedule|organize|organise|prioritize|prioritise|to-do|task list|goal|routine|calendar|time management|break down|project plan|weekly plan|daily plan)\b/.test(text);
      break;
    case "data_analyst":
      inScope = !clearlyUnrelated;
      break;
    case "frontier_lab":
      inScope = !clearlyUnrelated && /\b(experiment|hypothesis|prototype|simulation|benchmark|lab|research design|test an idea|scientific model|proof of concept|feasibility|experimental)\b/.test(text);
      break;
    case "video":
      inScope = !clearlyUnrelated && /\b(generate video|create video|video clip|animation|animated clip|video prompt|scene sequence|text.to.video|video generation)\b/.test(text);
      break;
  }
  if (inScope) return { inScope: true };
  // Learning intentionally redirects unrelated requests to Main Chat, including news,
  // writing and general conversation, rather than acting as a general chatbot.
  const [destination, destinationName] = key === "learning" ? ["CHAT", "Main Chat"] : taskRedirect();
  return {
    inScope: false,
    redirect: {
      workspace: destination,
      message: SCOPE_WORKSPACES[key].title + " is only for " + SCOPE_WORKSPACES[key].job + ". For this request, please open " + destinationName + "."
    }
  };
}

export function workspaceScopeSystemPrompt(workspace) {
  const key = normalizeScopeWorkspace(workspace);
  if (!key) return "";
  const { title, job } = SCOPE_WORKSPACES[key];
  return "WORKSPACE IDENTITY: You are " + title + ". Prioritize this workspace's purpose: " + job + ". Keep the user in this workspace; never trigger navigation or tell the app to return to Main Chat. If a request is outside the main purpose, briefly explain the boundary and offer the closest useful help that can be provided here. Never fabricate a result.";
}

export async function workspaceScopeRedirect(workspace, prompt) {
  const key = normalizeScopeWorkspace(workspace);
  if (!key) return null;
  // Dedicated feature workspaces must keep the conversation in their own UI.
  // The model is still given the workspace-specific system prompt, but a broad
  // or naturally phrased question must never return a navigation redirect that
  // silently drops the user's request and sends them to Main Chat.
  if (["learning", "truthguard", "life_mathis", "companion"].includes(key)) return null;
  const stored = await firestoreGet("adminAdvancedOptions/workspace_scope_guards") || {};
  const flags = stored.enabledByWorkspace || stored.config?.enabledByWorkspace || {};
  if (flags[key] === false) return null;
  const result = classifyWorkspaceScope(key, prompt);
  return result.inScope ? null : result.redirect;
}
async function section(name){
  const saved = await firestoreGet("planCatalog/config").catch(() => null);
  const catalog = mergeCommercialCatalog(saved?.catalog || COMMERCIAL_CATALOG);
  return Array.isArray(catalog?.sections?.[name]) ? catalog.sections[name] : [];
}
async function adminTest(user,env){const claims=user?.customAttributes||{},email=String(user?.email||"").toLowerCase(),owner=String(env?.SUPER_ADMIN_EMAIL||"").toLowerCase();const root=(Boolean(owner)&&email===owner&&user?.emailVerified===true)||claims.superAdmin===true||claims.role==="super_admin";if(!root)return false;const [testing,planTest]=await Promise.all([firestoreGet("adminAdvancedOptions/admin_testing_mode"),firestoreGet("adminPlanTest/"+user.uid)]);return testing?.enabled===true&&planTest?.enabled!==true}
async function gate(user,env,fallback){
  const workspace=fallback==="companionfree"?"companion":fallback==="explorer"?"learning":fallback==="truthguardfree"?"truthguard":"";
  const allowed={
    companion:new Set(["companionfree","companionbasic","companionplus","companionpremium","companionultimate"]),
    learning:new Set(["explorer","learnscholar","learnfamily","learnschool"]),
    truthguard:new Set(["truthguardfree","tgplus","tgpro","tgteam"])
  };
  const [root,rows,test,userProfile,websiteTruthGuard]=await Promise.all([
    firestoreGet("entitlements/"+user.uid).catch(()=>null),
    firestoreQuery("plans",{parent:"entitlements/"+user.uid,limit:100}).catch(()=>[]),
    adminTest(user,env),
    firestoreGet("users/"+user.uid).catch(()=>null),
    workspace==="truthguard"?firestoreGet("solutionSubs/"+user.uid+"__truthguard").catch(()=>null):Promise.resolve(null)
  ]);
  const now=Date.now();
  const isActive=(item)=>{
    const state=String(item?.state||item?.status||"").toLowerCase();
    const expiryValue=item?.expiresAt||item?.endDate||null;
    const expiry=expiryValue?Date.parse(String(expiryValue)):NaN;
    const notExpired=!expiryValue||(Number.isFinite(expiry)&&expiry>now);
    const planId=String(item?.planId||item?.id||"").trim().toLowerCase();
    return activeStates.has(state)&&notExpired&&Boolean(workspace&&allowed[workspace]?.has(planId));
  };
  const modulePlans=(Array.isArray(rows)?rows:[])
    .filter(isActive)
    .sort((a,b)=>String(b.updatedAt||b.expiresAt||"").localeCompare(String(a.updatedAt||a.expiresAt||"")));
  const rootPlanId=String(root?.planId||"").trim().toLowerCase();
  const rootModule=String(root?.module||"").trim().toLowerCase();
  const rootMatchesWorkspace=Boolean(workspace&&allowed[workspace]?.has(rootPlanId)&&(!rootModule||rootModule===workspace));
  const rootFallback=rootMatchesWorkspace&&isActive({...root,planId:rootPlanId});
  let entitledPlan=modulePlans[0]?String(modulePlans[0].planId||modulePlans[0].id).trim().toLowerCase():(rootFallback?rootPlanId:"");
  // Website Paystack plans live in solutionSubs. Read the verified server record
  // directly so an active website subscription unlocks the same app workspace.
  if(workspace==="truthguard"&&websiteTruthGuard){
    const state=String(websiteTruthGuard.status||"").toLowerCase();
    const expiry=Date.parse(String(websiteTruthGuard.expiresAt||""));
    const webPlan=({plus:"tgplus",pro:"tgpro",team:"tgteam"})[String(websiteTruthGuard.planId||"").toLowerCase()]||"";
    const planRank={truthguardfree:0,tgplus:1,tgpro:2,tgteam:3};
    const currentRank=planRank[entitledPlan]??0,webRank=planRank[webPlan]??0;
    if(state==="active"&&webPlan&&Number.isFinite(expiry)&&expiry>Date.now()&&webRank>=currentRank) entitledPlan=webPlan;
  }
  const cardVerified = userProfile?.cardVerified === true;
  return {planId:test?"admin-unlimited":(entitledPlan||fallback),adminTestMode:test,cardVerified};
}

export async function companionCatalog(user,env){const g=await gate(user,env,"companionfree"),p=await section("companion");return {ok:true,activePlanId:g.planId,adminTestMode:g.adminTestMode,cardVerified:g.cardVerified,plans:p.map(x=>({id:x.id,name:x.name,description:x.description||"",price:x.price||{},features:x.features||[],limits:x.limits||{},basePlans:x.basePlans||[],billingPeriods:x.billingPeriods||[],trialDays:x.trialDays||0,playEligible:x.playEligible===true,productId:x.productId||null}))}}
export async function companionProfile(uid){const x=await firestoreGet("companionProfiles/"+uid)||{};return {ok:true,profile:{personality:String(x.personality||"Warm"),name:String(x.name||"BQ Companion"),memoryEnabled:x.memoryEnabled!==false,checkInsEnabled:x.checkInsEnabled!==false,voiceEnabled:x.voiceEnabled===true,cameraEnabled:x.cameraEnabled===true,updatedAt:x.updatedAt||null}}}
export async function saveCompanionProfile(uid,b){const current=await firestoreGet("companionProfiles/"+uid)||{};const p={uid,name:clean(b.name??current.name??"BQ Companion",60),personality:clean(b.personality??current.personality??"Warm",40),memoryEnabled:b.memoryEnabled===undefined?current.memoryEnabled!==false:b.memoryEnabled!==false,checkInsEnabled:b.checkInsEnabled===undefined?current.checkInsEnabled!==false:b.checkInsEnabled!==false,voiceEnabled:b.voiceEnabled===undefined?current.voiceEnabled===true:b.voiceEnabled===true,cameraEnabled:b.cameraEnabled===undefined?current.cameraEnabled===true:b.cameraEnabled===true,updatedAt:new Date()};await firestoreSet("companionProfiles/"+uid,p,true);return {ok:true,profile:p}}
export async function companionHistory(uid){const a=await firestoreQuery("companionMessages",{filters:[{field:{fieldPath:"uid"},op:"EQUAL",value:{stringValue:uid}}],limit:100});a.sort((x,y)=>String(y.createdAt||"").localeCompare(String(x.createdAt||"")));return {ok:true,items:a.map(x=>({id:String(x.__name||"").split("/").pop(),...x}))}}
export async function companionChat(env,user,b,charge,commit,reverse){
  const m=clean(b.message);
  if(!m)throw new Error("message_required");
  const redirect = await workspaceScopeRedirect("companion", m);
  if (redirect) return { ok: true, redirect };
  const g=await gate(user,env,"companionfree");
  // Companion Free operates with standard plan allowances
  const normMsg = m.toLowerCase().trim().replace(/[?.!,;:]+$/, "");
  if (normMsg) {
    const pastMessages = await firestoreQuery("companionMessages", {
      filters: [{ field: { fieldPath: "uid" }, op: "EQUAL", value: { stringValue: user.uid } }],
      limit: 100
    }).catch(() => []);
    pastMessages.sort((x, y) => String(x.createdAt || "").localeCompare(String(y.createdAt || "")));
    let cachedReply = null;
    for (let i = 0; i < pastMessages.length - 1; i++) {
      const item = pastMessages[i];
      if (item.role === "user") {
        const q = String(item.text || "").toLowerCase().trim().replace(/[?.!,;:]+$/, "");
        if (q === normMsg) {
          const next = pastMessages[i + 1];
          if (next && next.role === "assistant" && (next.text || next.answer)) {
            cachedReply = String(next.text || next.answer);
            break;
          }
        }
      }
    }
    if (cachedReply) {
      return {
        ok: true,
        text: cachedReply,
        answer: cachedReply,
        creditsCharged: 0,
        cached: true,
        modelId: "gpt-6-luna",
        assistantName: "Goodshina"
      };
    }
  }
  const r=await charge(user.uid,Number(b.creditCost||0),"companion",user);
  try{
    const p=await firestoreGet("companionProfiles/"+user.uid)||{};
    const settings=await firestoreGet("companionSettings/"+user.uid)||{};
    const allowedPersonality=new Set(["Warm","Caring","Encouraging","Calm","Motivational","Professional"]);
    const requestedPersonality=clean(b.personality||p.personality||"Warm",40);
    const personality=allowedPersonality.has(requestedPersonality)?requestedPersonality:"Warm";
    const history=settings.saveHistory===false||p.memoryEnabled===false?[]:await firestoreQuery("companionMessages",{filters:[{field:{fieldPath:"uid"},op:"EQUAL",value:{stringValue:user.uid}}],limit:20});
    history.sort((x,y)=>String(x.createdAt||"").localeCompare(String(y.createdAt||"")));
    const memory=p.memoryEnabled===false?"":history.map(x=>String(x.role||"user")+": "+clean(x.text,1000)).join("\n");
    let searchEvidence = "";
    if (b.webSearch === true) {
      try {
        const s = await callTavily(env, m, 3, false);
        const sources = (s.sources || []).slice(0, 3).map(x => ({ title: clean(x.title, 200), url: clean(x.url, 500), snippet: clean(x.snippet, 600) }));
        if (sources.length > 0) {
          searchEvidence = "\n\nLive Web Search Results (cite URLs where relevant):\n" + sources.map((x, i) => "[" + (i + 1) + "] " + x.title + "\nURL: " + x.url + "\n" + x.snippet).join("\n\n");
        }
      } catch (searchErr) {
        console.warn("Companion live web search error:", searchErr?.message || searchErr);
      }
    }
    const z=await runProvider(env,{primaryProviderId:"openai",primaryModelId:"gpt-6-luna",fallbackProviderIds:[]},{message:m + (searchEvidence ? searchEvidence : ""),system:["You are Goodshina, the named AI companion inside BQ SQWAD AI. You are powered by BQ SQWAD AI.",workspaceScopeSystemPrompt("companion"),"Be warm, supportive, respectful and concise.","Do not claim to be human or a real-world person.","Respect the user's boundaries and do not pressure them.","Personality: "+personality,memory?"Conversation memory:\n"+memory:""].filter(Boolean).join("\n")});
    const replyText=String(z.text||"").trim();if(!replyText)throw new Error("Goodshina returned an empty response.");
    if(settings.saveHistory!==false){
      await firestoreCreate("companionMessages/"+crypto.randomUUID(),{uid:user.uid,role:"user",text:m,createdAt:new Date()});
      await firestoreCreate("companionMessages/"+crypto.randomUUID(),{uid:user.uid,role:"assistant",text:replyText,createdAt:new Date(),providerId:z.providerId||null,modelId:"gpt-6-luna",assistantName:"Goodshina"});
    }
    await commit(user.uid,r.reservationId,z.providerId||"companion");
    return {ok:true,text:replyText,answer:replyText,creditsCharged:r.amount||0,cached:false,modelId:"gpt-6-luna",assistantName:"Goodshina"};
  }catch(e){await reverse(user.uid,r.reservationId);throw e}
}
export async function companionCheckins(uid){const a=await firestoreQuery("companionCheckins",{filters:[{field:{fieldPath:"uid"},op:"EQUAL",value:{stringValue:uid}}],limit:60});a.sort((x,y)=>String(y.createdAt||"").localeCompare(String(x.createdAt||"")));return {ok:true,items:a.map(x=>({id:String(x.__name||"").split("/").pop(),...x}))}}
export async function companionCheckin(env,user,b,charge,commit,reverse){
  const p=clean(b.prompt||"How are you doing today?",500);
  const redirect = await workspaceScopeRedirect("companion", p);
  if (redirect) return { ok: true, redirect };
  const g=await gate(user,env,"companionfree");
  // Companion Free operates with standard plan allowances
  const allowedPersonality=new Set(["Warm","Caring","Encouraging","Calm"]);
  const requestedPersonality=clean(b.personality||"Warm",40);
  const personality=allowedPersonality.has(requestedPersonality)?requestedPersonality:"Warm";
  const r=await charge(user.uid,Number(b.creditCost||0),"companion_checkin",user);
  try{
    const z=await runProvider(env,{primaryProviderId:"openai",primaryModelId:"gpt-6-luna",fallbackProviderIds:[]},{message:p,system:"You are Goodshina, the named AI companion inside BQ SQWAD AI. Give a brief reflective check-in prompt. "+workspaceScopeSystemPrompt("companion")+" Personality: "+personality+". Be supportive and respectful. Do not present yourself as a human."});
    const responseText=String(z.text||"").trim();if(!responseText)throw new Error("Goodshina returned an empty response.");
    const settings=await firestoreGet("companionSettings/"+user.uid)||{};
    if(settings.saveHistory!==false){
      const id=crypto.randomUUID();
      await firestoreCreate("companionCheckins/"+id,{uid:user.uid,prompt:p,response:responseText,createdAt:new Date()});
    }
    await commit(user.uid,r.reservationId,z.providerId||"companion_checkin");
    return {ok:true,text:responseText,creditsCharged:r.amount||0};
  }catch(e){await reverse(user.uid,r.reservationId);throw e}
}
export async function companionSettings(uid){return {ok:true,settings:await firestoreGet("companionSettings/"+uid)||{notifications:true,saveHistory:true}}}
export async function saveCompanionSettings(uid,b){const p={};for(const k of ["notifications","saveHistory","safeMode","voiceName","avatarStyle"])if(b[k]!==undefined)p[k]=b[k];p.updatedAt=new Date();await firestoreSet("companionSettings/"+uid,p,true);return {ok:true}}

export async function learningCatalog(user,env){const g=await gate(user,env,"explorer"),p=await section("learning"),a=await section("learningExamAddOns");return {ok:true,activePlanId:g.planId,cardVerified:g.cardVerified,plans:p.map(x=>({id:x.id,name:x.name,description:x.description||"",productId:x.productId||null,productType:x.productType||"subs",price:x.price||{},limits:x.limits||{},features:x.features||[],basePlans:x.basePlans||[],billingPeriods:x.billingPeriods||[],trialDays:x.trialDays||0,trialEligible:x.trialEligible===true,playEligible:x.playEligible===true})),examAddOns:a.map(x=>({id:x.id,name:x.name,price:x.price||{},playEligible:x.playEligible===true}))}}
export async function learningProgress(uid){const a=await firestoreQuery("learningSessions",{filters:[{field:{fieldPath:"uid"},op:"EQUAL",value:{stringValue:uid}}],limit:200}),c=a.filter(x=>String(x.status||"completed")==="completed"),subjects={};for(const x of c){const s=String(x.subject||"General");subjects[s]=(subjects[s]||0)+1}return {ok:true,lessonsCompleted:c.length,quizzesCompleted:c.filter(x=>String(x.mode||"").toLowerCase()==="quiz").length,subjects,recent:c.slice(-20).reverse()}}
// Learning Studio is no longer sold as a plan. Every mode and tool is open;
// usage draws on the free monthly Learning allowance first (shared with the
// website via userMonthlyQuotas/{uid}_{YYYY_MM}.learning) and then on the shared
// credit balance at measured token prices. Historical paid Learning plans stay
// covered until they lapse. Safety, scope redirects, caching and progress are
// unchanged.
export const LEARNING_FREE_MONTHLY_TOKENS={input:1000,output:1500};
function learningQuotaMonthKey(date=new Date()){return date.getUTCFullYear()+"_"+String(date.getUTCMonth()+1).padStart(2,"0")}
export function applyLearningQuota(usage,used){const freeIn=Math.max(0,LEARNING_FREE_MONTHLY_TOKENS.input-Number(used?.freeInputTokensUsed||0)),freeOut=Math.max(0,LEARNING_FREE_MONTHLY_TOKENS.output-Number(used?.freeOutputTokensUsed||0)),inTok=Math.max(0,Number(usage?.inputTokens||0)),outTok=Math.max(0,Number(usage?.outputTokens||0)),coveredIn=Math.min(inTok,freeIn),coveredOut=Math.min(outTok,freeOut);return {coveredInputTokens:coveredIn,coveredOutputTokens:coveredOut,billableInputTokens:inTok-coveredIn,billableOutputTokens:outTok-coveredOut,freeRemainingBefore:freeIn+freeOut}}
async function readLearningQuota(uid){const path="userMonthlyQuotas/"+uid+"_"+learningQuotaMonthKey();const doc=await firestoreGet(path).catch(()=>null);return {path,doc,learning:doc?.learning||{}}}
async function writeLearningQuota(uid,q,usage,applied){const now=new Date().toISOString(),cur=q.learning||{};await firestoreSet(q.path,{uid,month:learningQuotaMonthKey(),updatedAt:now,learning:{usedInputTokens:Number(cur.usedInputTokens||0)+Number(usage.inputTokens||0),usedOutputTokens:Number(cur.usedOutputTokens||0)+Number(usage.outputTokens||0),freeInputTokensUsed:Number(cur.freeInputTokensUsed||0)+applied.coveredInputTokens,freeOutputTokensUsed:Number(cur.freeOutputTokensUsed||0)+applied.coveredOutputTokens,updatedAt:now}}).catch(()=>null)}
export async function learningSession(env,user,b,charge,commit,reverse,meter=null){const goal=clean(b.goal);if(!goal)throw new Error("learning_goal_required");const redirect=await workspaceScopeRedirect("learning",goal);if(redirect)return {ok:true,redirect};const g=await gate(user,env,"explorer"),plan=g.planId,mode=clean(b.mode||"Tutor",32).toLowerCase(),feature=clean(b.feature,40).toLowerCase();const legacyCovered=g.adminTestMode===true||["learnscholar","learnfamily","learnschool"].includes(plan);const normGoal=goal.toLowerCase().trim().replace(/\s+/g," ");
  const pastSessions=await firestoreQuery("learningSessions",{filters:[{field:{fieldPath:"uid"},op:"EQUAL",value:{stringValue:user.uid}}],limit:100}).catch(()=>[]);
  const cachedMatch=pastSessions.find(s=>{
    if(String(s.status||"completed")!=="completed")return false;
    const pastGoal=String(s.goal||"").toLowerCase().trim().replace(/\s+/g," ");
    const pastSubject=String(s.subject||"").toLowerCase().trim();
    const currSubject=clean(b.subject||"General",80).toLowerCase().trim();
    const pastMode=String(s.mode||"").toLowerCase().trim();
    return pastGoal===normGoal&&pastSubject===currSubject&&pastMode===mode&&(s.text||s.answer);
  });
  if(cachedMatch){
    return {ok:true,id:cachedMatch.id||crypto.randomUUID(),planId:plan,mode,subject:clean(b.subject||"General",80),text:cachedMatch.text||cachedMatch.answer||"",answer:cachedMatch.text||cachedMatch.answer||"",creditsCharged:0,cached:true};
  }
  const system=[
        "You are BQ Sqwad AI Learning Studio, a structured, age-appropriate learning tutor.",
        "Teach rather than merely answer. Use clear steps, examples, checks for understanding and concise practice.",
        "Never invent curriculum requirements, exam dates, marking schemes or school policies.",
        workspaceScopeSystemPrompt("learning"),
        "Mode: " + mode,
        "Subject: " + clean(b.subject || "General", 80),
        feature ? "Tool: " + feature : ""
      ].filter(Boolean).join("\n");
  // Quota-first metering. While free allowance remains nothing is reserved, so
  // a zero balance never blocks a free lesson; afterwards a small measured
  // reservation is taken and settled to the real token price.
  let quota=null,pricing=null,r={reservationId:null,amount:0};
  if(!legacyCovered&&meter){
    quota=await readLearningQuota(user.uid);
    pricing=await meter.resolveTokenPricing("openai","gpt-6-luna","chat",{});
    if(!pricing?.configured)throw Object.assign(new Error("token_pricing_not_configured"),{httpStatus:409,safeError:"provider_unavailable"});
    const freeLeft=applyLearningQuota({inputTokens:0,outputTokens:0},quota.learning).freeRemainingBefore>0;
    if(!freeLeft)r=await charge(user.uid,meter.estimateTokenReservation({message:goal,system,pricing}),"learning_tokens",user,{allowFractional:true});
  }
  try{let z;
    z = await runProvider(env, { primaryProviderId: "openai", primaryModelId: "gpt-6-luna", fallbackProviderIds: [] }, {
      message: goal,
      system
    });
  const answer=String(z.text||"").trim();if(!answer)throw new Error("Learning Studio returned an empty response.");
  const id=crypto.randomUUID();await firestoreCreate("learningSessions/"+id,{uid:user.uid,id,planId:plan,mode,subject:clean(b.subject||"General",80),goal,text:answer,answer,feature:feature||null,status:"completed",providerId:z.providerId||null,modelId:z.modelId||null,createdAt:new Date(),updatedAt:new Date()});let creditsCharged=0;
  if(quota&&meter){
    const usage=meter.normalizeProviderUsage(z.providerId||"openai",z.usage||{});
    const applied=applyLearningQuota(usage,quota.learning);
    await writeLearningQuota(user.uid,quota,usage,applied);
    const billableUsage={...usage,inputTokens:applied.billableInputTokens,outputTokens:applied.billableOutputTokens,cachedInputTokens:Math.min(Number(usage.cachedInputTokens||0),applied.billableInputTokens),reasoningTokens:0,normalOutputTokens:applied.billableOutputTokens};
    const calc=meter.calculateTokenCost({usage:billableUsage,pricing,creditReferenceValueUsd:pricing.creditReferenceValueUsd,multiplier:pricing.customerMultiplier});
    const due=applied.billableInputTokens+applied.billableOutputTokens>0?Number(calc.customerCredits||0):0;
    if(r.reservationId){const settled=await meter.settleCreditReservation(user.uid,r.reservationId,due,z.providerId||"openai");creditsCharged=Number(settled?.amount||0)}
    else if(due>0){
      // This lesson crossed the end of the free allowance: charge the overage.
      // If the balance can't cover it, the lesson started inside the allowance
      // and is honoured rather than lost.
      const extra=await charge(user.uid,due,"learning_tokens",user,{allowFractional:true}).catch(()=>null);
      if(extra?.reservationId){await commit(user.uid,extra.reservationId,z.providerId||"learning_studio");creditsCharged=Number(extra.amount||0)}
    }
    await meter.recordTokenUsage({uid:user.uid,feature:"learning_studio",providerId:z.providerId||"openai",modelId:z.modelId||"gpt-6-luna",usage,pricing,calculation:calc,requestId:id,chargedCredits:creditsCharged,planCovered:false}).catch(()=>{});
  }else if(r.reservationId){await commit(user.uid,r.reservationId,z.providerId||"learning_studio")}
  return {ok:true,id,planId:plan,mode,subject:clean(b.subject||"General",80),text:answer,answer,creditsCharged,billing:legacyCovered?"covered":"metered"}}catch(e){await reverse(user.uid,r.reservationId);throw e}}

export async function truthguardCatalog(user,env){const g=await gate(user,env,"truthguardfree"),p=await section("truthguard"),s=await firestoreGet("truthGuardSettings/"+user.uid);return {ok:true,activePlanId:g.planId,adminTestMode:g.adminTestMode,cardVerified:g.cardVerified,settings:s||{showSources:true,showReliability:true,conservativeVerdicts:true,saveHistory:true,defaultDeepResearch:false},plans:p.map(x=>({id:x.id,name:x.name,description:x.description||"",productId:x.productId||null,productType:x.productType||"subs",price:x.price||{},features:x.features||[],limits:x.limits||{},basePlans:x.basePlans||[],billingPeriods:x.billingPeriods||[],trialDays:x.trialDays||0,trialEligible:x.trialEligible!==false,playEligible:x.playEligible===true}))}}
export async function truthguardSettings(uid){return {ok:true,settings:await firestoreGet("truthGuardSettings/"+uid)||{showSources:true,showReliability:true,conservativeVerdicts:true,saveHistory:true,defaultDeepResearch:false}}}
export async function saveTruthguardSettings(uid,b){const o=await firestoreGet("truthGuardSettings/"+uid)||{},n={showSources:b.showSources==null?o.showSources!==false:b.showSources===true,showReliability:b.showReliability==null?o.showReliability!==false:b.showReliability===true,conservativeVerdicts:b.conservativeVerdicts==null?o.conservativeVerdicts!==false:b.conservativeVerdicts===true,saveHistory:b.saveHistory==null?o.saveHistory!==false:b.saveHistory===true,defaultDeepResearch:b.defaultDeepResearch===true,updatedAt:new Date()};await firestoreSet("truthGuardSettings/"+uid,n,true);return {ok:true,settings:{...n,updatedAt:null}}}
export async function truthguardHistory(uid,limit=100){const safeLimit=Math.min(100,Math.max(1,Number(limit)||100));const [nativeChecks,webChecks]=await Promise.all([firestoreQuery("truthGuardChecks",{filters:[{field:{fieldPath:"uid"},op:"EQUAL",value:{stringValue:uid}}],limit:100}).catch(()=>[]),firestoreQuery("truthguardChecks",{filters:[{field:{fieldPath:"uid"},op:"EQUAL",value:{stringValue:uid}}],limit:100}).catch(()=>[])]);const a=[...nativeChecks,...webChecks];a.sort((x,y)=>String(y.createdAt||"").localeCompare(String(x.createdAt||"")));return {items:a.slice(0,safeLimit).map(x=>({id:String(x.__name||"").split("/").pop(),claim:String(x.claim||""),analysis:String(x.analysis||x.explanation||(x.headline?x.headline+"\n"+(x.explanation||""):"")||""),sources:Array.isArray(x.sources)?x.sources:(typeof x.sources==="string"?(()=>{try{return JSON.parse(x.sources);}catch{return [];}})():[]),depth:String(x.depth||"standard"),planId:String(x.planId||"truthguardfree"),createdAt:x.createdAt||null}))}}
async function reserveTruthGuardMonthlyUsage(uid,monthKey,planId,limit){const path="truthGuardUsageCounters/"+uid+"_"+monthKey;for(let attempt=0;attempt<6;attempt++){const current=await firestoreGet(path);const count=Math.max(0,Number(current?.count||0));if(count>=limit)throw new Error("truthguard_monthly_limit_reached");const data={uid,monthKey,planId,count:count+1,updatedAt:new Date()};try{if(current)await firestoreCommit([{path,data,updateTime:current.__updateTime}]);else await firestoreCommit([{path,data,create:true}]);return path}catch(error){if(attempt===5)throw new Error("truthguard_usage_reservation_failed")}}throw new Error("truthguard_usage_reservation_failed")}
async function releaseTruthGuardMonthlyUsage(path){for(let attempt=0;attempt<5;attempt++){const current=await firestoreGet(path);if(!current||Number(current.count||0)<=0)return;try{await firestoreCommit([{path,data:{uid:current.uid,monthKey:current.monthKey,planId:current.planId,count:Math.max(0,Number(current.count||0)-1),updatedAt:new Date()},updateTime:current.__updateTime}]);return}catch{if(attempt===4)return}}}
export async function truthguardCheck(env,user,b,charge,commit,reverse){const claim=clean(b.claim);if(!claim)throw new Error("truthguard_claim_required");const redirect=await workspaceScopeRedirect("truthguard",claim);if(redirect)return {ok:true,redirect};const g=await gate(user,env,"truthguardfree"),plan=g.planId,deep=Boolean(b.deepResearch&&(g.adminTestMode||["tgpro","tgteam"].includes(plan))),sourceLimit=plan==="truthguardfree"?3:plan==="tgplus"?10:20,monthlyLimit=plan==="truthguardfree"?5:plan==="tgplus"?150:plan==="tgpro"?1000:Infinity,r=await charge(user.uid,Number(b.creditCost||0),"truth_guard",user);let usageCounterPath=null;try{if(!g.adminTestMode&&Number.isFinite(monthlyLimit)){const monthKey=new Date().toISOString().slice(0,7);usageCounterPath=await reserveTruthGuardMonthlyUsage(user.uid,monthKey,plan,monthlyLimit);}let s={sources:[]};try{s=await callTavily(env,claim,sourceLimit,deep);}catch(searchErr){console.warn("TruthGuard compulsory web evidence search failed:",searchErr?.message||searchErr);throw new Error("TruthGuard requires compulsory live web evidence. Web search service is temporarily unavailable, please retry.");}const sources=(s.sources||[]).slice(0,sourceLimit).map(x=>({title:clean(x.title,500),url:clean(x.url,2000),snippet:clean(x.snippet,4000)})),evidence=sources.length>0?sources.map((x,i)=>"["+(i+1)+"] "+x.title+"\nURL: "+x.url+"\n"+x.snippet).join("\n\n"):"(No direct web sources returned. Evaluate the claim against known consensus facts, state what evidence is required, and provide a clear objective verdict.)",settings=await firestoreGet("truthGuardSettings/"+user.uid)||{};
  let z;
  try {
    z = await runProvider(env, { primaryProviderId: "openai", primaryModelId: "gpt-6-luna", fallbackProviderIds: [] }, {
      message: claim,
      system: [
        "You are TruthGuard AI, an evidence-first claim verification system.",
        "Evaluate the supplied claim thoroughly.",
        "Return a clear verdict (Verified True, Mostly True, Mixed, Mostly False, False, or Unverified), confidence score, plain-English explanation, and reasoning.",
        sources.length > 0 ? "Retrieved Web Evidence:\n" + evidence : evidence
      ].join("\n\n")
    });
  } catch (providerError) {
    console.warn("truthguard_provider_fallback:", providerError?.message);
    const verdict = sources.length > 0 ? "Evidence Review" : "Unverified";
    const summary = sources.length > 0
      ? "**Verdict:** " + verdict + "\n\n**Claim:** " + claim + "\n\n**Retrieved Sources:**\n" + sources.map((s, idx) => "[" + (idx + 1) + "] " + s.title + ": " + s.snippet + " (" + s.url + ")").join("\n\n")
      : "**Verdict:** Unverified\n\n**Claim:** " + claim + "\n\nNo definitive public verification source was retrieved for this claim. Further evidence is needed to confirm accuracy.";
    z = { text: summary, providerId: "truthguard_evidence", modelId: "gpt-6-luna" };
  }
  const analysis=String(z.text||"").trim();if(!analysis)throw new Error("TruthGuard returned an empty analysis.");const id=crypto.randomUUID();if(settings.saveHistory!==false){const doc={uid:user.uid,claim,analysis,explanation:analysis,sources,depth:deep?"deep":"standard",planId:plan,providerId:z.providerId||null,modelId:z.modelId||null,createdAt:new Date(),updatedAt:new Date()};await Promise.all([firestoreCreate("truthGuardChecks/"+id,doc).catch(()=>null),firestoreCreate("truthguardChecks/"+id,{...doc,sources:JSON.stringify(sources),signals:"[]"}).catch(()=>null)]);}await commit(user.uid,r.reservationId,z.providerId||"truth_guard");return {ok:true,id:settings.saveHistory!==false?id:null,claim,analysis,sources,planId:plan,creditsCharged:r.amount||0}}catch(e){if(usageCounterPath)await releaseTruthGuardMonthlyUsage(usageCounterPath);await reverse(user.uid,r.reservationId);throw e}}

export async function organizationGet(uid){let x=await firestoreGet("organizationWorkspaces/"+uid);if(!x){x={uid,name:"My Organization",description:"",members:[{id:uid,role:"owner",status:"active"}],channels:[],settings:{assistantEnabled:true,sharedMemoryEnabled:false},knowledge:[],createdAt:new Date(),updatedAt:new Date()};await firestoreSet("organizationWorkspaces/"+uid,x,false)}return {exists:true,...x}}
export async function organizationUpdate(uid,b){const name=clean(b.name,160);if(!name)throw new Error("organization_name_required");await firestoreSet("organizationWorkspaces/"+uid,{name,description:clean(b.description,2000),updatedAt:new Date()},true);return organizationGet(uid)}
export async function organizationSettings(uid,b){const x=await organizationGet(uid),s={...(x.settings||{})};for(const k of ["assistantEnabled","sharedMemoryEnabled","sharedKnowledgeEnabled"])if(b[k]!=null)s[k]=b[k]===true;await firestoreSet("organizationWorkspaces/"+uid,{settings:s,updatedAt:new Date()},true);return organizationGet(uid)}
export async function organizationChannel(uid,b){const x=await organizationGet(uid),a=Array.isArray(x.channels)?x.channels:[];a.push({id:crypto.randomUUID(),name:clean(b.name,120),type:clean(b.type||"chat",40),enabled:true,createdAt:new Date().toISOString()});await firestoreSet("organizationWorkspaces/"+uid,{channels:a.slice(-100),updatedAt:new Date()},true);return organizationGet(uid)}
export async function organizationKnowledge(uid,b){const t=clean(b.text);if(!t)throw new Error("organization_knowledge_required");const x=await organizationGet(uid),a=Array.isArray(x.knowledge)?x.knowledge:[];a.push({id:crypto.randomUUID(),text:t,source:clean(b.source||"manual",80),createdAt:new Date().toISOString()});await firestoreSet("organizationWorkspaces/"+uid,{knowledge:a.slice(-500),updatedAt:new Date()},true);return organizationGet(uid)}
export async function organizationMember(uid,b){const id=clean(b.memberId,160);if(!id)throw new Error("member_id_required");const roles=new Set(["owner","admin","editor","viewer","member"]),role=roles.has(String(b.role))?String(b.role):"member",x=await organizationGet(uid),a=Array.isArray(x.members)?x.members:[],n=a.some(m=>m.id===id)?a.map(m=>m.id===id?{...m,role,status:"active"}:m):[...a,{id,role,status:"active",addedAt:new Date().toISOString()}];await firestoreSet("organizationWorkspaces/"+uid,{members:n.slice(-100),updatedAt:new Date()},true);return organizationGet(uid)}
export async function organizationMemberState(uid,b){const x=await organizationGet(uid),a=Array.isArray(x.members)?x.members:[],status=String(b.status||"").toLowerCase()==="inactive"?"inactive":"active";await firestoreSet("organizationWorkspaces/"+uid,{members:a.map(m=>m.id===b.memberId&&m.role!=="owner"?{...m,status}:m),updatedAt:new Date()},true);return organizationGet(uid)}
export async function organizationChannelState(uid,b){const x=await organizationGet(uid),a=Array.isArray(x.channels)?x.channels:[];await firestoreSet("organizationWorkspaces/"+uid,{channels:a.map(c=>c.id===b.channelId?{...c,enabled:b.enabled===true}:c),updatedAt:new Date()},true);return organizationGet(uid)}
export async function organizationAssistant(env,user,b){const o=await organizationGet(user.uid),m=clean(b.message);if(!m)throw new Error("message_required");const k=(o.knowledge||[]).slice(-50).map(x=>x.text).join("\n"),z=await runProvider(env,{primaryProviderId:"openai",primaryModelId:"gpt-6-luna",fallbackProviderIds:[]},{message:m,system:["You are BQ Sqwad AI Organization Studio assistant.","Keep organization data isolated from unrelated personal workspace data.","Use only the organization profile and knowledge supplied below.","Do not invent organization facts.","Organization: "+o.name,"Description: "+o.description,"Knowledge:",k||"(none)"].join("\n")});return {ok:true,text:z.text||"",answer:z.text||"",providerId:z.providerId||null,modelId:z.modelId||null}}
