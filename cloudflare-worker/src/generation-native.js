import { retainFileBoxItems } from "./file-box-retention.js";
import { firestoreGet, firestoreCreate, firestoreDelete, firestoreCommit, uploadSupabaseStorageObject, deleteSupabaseStorageObject } from "./firebase.js";
import { calculateTokenCost } from "./token-billing-native.js";

const ALLOWED_OPENAI_IMAGE_MODELS = new Set(["gpt-image-2.5-sunburst"]);
const ALLOWED_IMAGE_SIZES = new Set(["1024x1024", "1024x1536", "1536x1024", "auto"]);
const ALLOWED_IMAGE_QUALITIES = new Set(["low", "medium", "high", "auto"]);

async function enforceFreeDailyImageGeneration(uid) {
  const user = await firestoreGet("users/" + String(uid));
  if (!user) throw new Error("Account not found.");
  const everPaid = user.hasEverPurchasedCredits === true || user.hasEverSubscribed === true ||
    (String(user.subscriptionPlan || "free").toLowerCase() !== "free" && String(user.subscriptionPlan || "").length > 0);
  if (everPaid) return false;
  const paidCredits = Math.max(0, Number(user.credits || 0));
  const subLive = user.subExpiresAt && Date.parse(String(user.subExpiresAt)) > Date.now();
  const subscriptionCredits = subLive ? Math.max(0, Number(user.subCredits || 0)) : 0;
  const dailyCredits = Math.max(0, Number(user.dailyFreeCredits || 0));
  return dailyCredits >= 1 || paidCredits + subscriptionCredits <= 0;
}

function resolveAllowedOpenAIImageModel(requested) {
  const model = String(requested || "").trim();
  return ALLOWED_OPENAI_IMAGE_MODELS.has(model) ? model : "gpt-image-2.5-sunburst";
}

function resolveImageSize(value) {
  const size = String(value || "1024x1024").trim();
  return ALLOWED_IMAGE_SIZES.has(size) ? size : "1024x1024";
}

function resolveImageQuality(value) {
  const quality = String(value || "medium").trim().toLowerCase();
  return ALLOWED_IMAGE_QUALITIES.has(quality) ? quality : "medium";
}
function normalizeImageUsage(raw) {
  if (!raw || typeof raw !== "object") return null;
  const inputDetails = raw.input_tokens_details || {};
  const outputDetails = raw.output_tokens_details || {};
  const inputTokens = Number(raw.input_tokens || 0);
  const outputTokens = Number(raw.output_tokens || 0);
  const inputImageTokens = Number(inputDetails.image_tokens || 0);
  const cachedInputImageTokens = Number(inputDetails.cached_image_tokens || 0);
  const cachedInputTokens = Number(inputDetails.cached_text_tokens || inputDetails.cached_tokens || 0);
  const outputImageTokens = Number(outputDetails.image_tokens || outputTokens || 0);
  const inputTextTokens = Number(inputDetails.text_tokens || Math.max(0, inputTokens - inputImageTokens));
  if (![inputTokens, outputTokens, inputImageTokens, cachedInputImageTokens, cachedInputTokens, outputImageTokens, inputTextTokens].every(Number.isFinite)) return null;
  if (cachedInputImageTokens > inputImageTokens || cachedInputTokens > inputTextTokens) return null;
  if (inputTokens + outputTokens <= 0) return null;
  return { inputTokens, inputImageTokens, inputTextTokens, cachedInputImageTokens, cachedInputTokens, outputTokens, outputImageTokens };
}


function fallbackImageUsage(prompt, size) {
  const textTokens = Math.max(1, Math.ceil(String(prompt || '').length / 4));
  const outputImageTokens = size === '1536x1024' || size === '1024x1536' ? 1500 : 1000;
  return {
    inputTokens: textTokens,
    inputImageTokens: 0,
    inputTextTokens: textTokens,
    cachedInputImageTokens: 0,
    cachedInputTokens: 0,
    outputTokens: outputImageTokens,
    outputImageTokens
  };
}

export function validateGeneratedImageBase64(encoded) {
  const value = String(encoded || "");
  if (!value || value.length > 28 * 1024 * 1024 || !/^[A-Za-z0-9+/]+={0,2}$/.test(value) || value.length % 4 !== 0) {
    throw Object.assign(new Error("image_generation_invalid_image_data"), { safeError: "image_generation_invalid_image_data" });
  }
  let bytes;
  try { bytes = Uint8Array.from(atob(value), (character) => character.charCodeAt(0)); }
  catch { throw Object.assign(new Error("image_generation_invalid_image_data"), { safeError: "image_generation_invalid_image_data" }); }
  const png = bytes.length >= 8 && bytes[0] === 0x89 && bytes[1] === 0x50 && bytes[2] === 0x4e && bytes[3] === 0x47 &&
    bytes[4] === 0x0d && bytes[5] === 0x0a && bytes[6] === 0x1a && bytes[7] === 0x0a;
  const jpeg = bytes.length >= 3 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff;
  const webp = bytes.length >= 12 && String.fromCharCode(...bytes.slice(0, 4)) === "RIFF" &&
    String.fromCharCode(...bytes.slice(8, 12)) === "WEBP";
  if (!png && !jpeg && !webp) {
    throw Object.assign(new Error("image_generation_invalid_image_data"), { safeError: "image_generation_invalid_image_data" });
  }
  return true;
}
async function persistGeneratedImage(user, encoded, id, prompt, operation = "generate") {
  const binary = atob(String(encoded || ""));
  const bytes = Uint8Array.from(binary, character => character.charCodeAt(0));
  const bucket = "photo";
  const objectPath = "users/" + String(user.uid) + "/images/" + id + "/generated.png";
  let uploaded = null;
  try {
    uploaded = await uploadSupabaseStorageObject(bucket, objectPath, bytes, "image/png");
  } catch (storageErr) {
    console.warn("supabase_storage_upload_failed:", storageErr?.message);
  }
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(String(prompt || "")));
  const promptHash = Array.from(new Uint8Array(digest)).map(value => value.toString(16).padStart(2, "0")).join("");
  const createdAt = new Date().toISOString();
  if (uploaded?.signedUrl) {
    try {
      await firestoreCreate("mediaObjects/" + id, {
        id, uid: String(user.uid), bucket, objectPath, generationId: id, requestId: id,
        contentType: "image/png", byteSize: bytes.byteLength, createdAt,
        sourcePlatform: "android", originalFileName: "generated.png", status: "ready"
      });
      await firestoreCreate("generatedImages/" + id, {
        id, uid: String(user.uid), createdAt, bytes: bytes.byteLength,
        promptHash, operation, storageBucket: bucket, storagePath: objectPath,
        contentType: "image/png", status: "ready", sourcePlatform: "android"
      });

      // Automatically sync generated media to the shared File Box. Use a
      // Firestore compare-and-set loop so a simultaneous upload cannot be
      // overwritten by this generated-image update.
      const newFileItem = {
        id,
        uid: String(user.uid),
        title: String(prompt || "Generated photo").trim().slice(0, 180),
        fileName: "photo-" + id.slice(0, 8) + ".png",
        mimeType: "image/png",
        size: bytes.byteLength,
        objectPath,
        bucket,
        url: uploaded.signedUrl,
        content: "",
        createdAt,
        expiresAt: new Date(Date.now() + 30 * 86400000).toISOString(),
        retentionDays: 30
      };
      let retained = null;
      let evicted = [];
      let lastFileBoxConflict = null;
      for (let attempt = 0; attempt < 5; attempt++) {
        const fileBoxDoc = await firestoreGet("fileBox/" + String(user.uid)).catch(() => null);
        const currentItems = Array.isArray(fileBoxDoc?.items) ? fileBoxDoc.items : [];
        const nowMs = Date.now();
        const expired = currentItems.filter(item => {
          const expiry = Date.parse(String(item.expiresAt || ""));
          return !Number.isFinite(expiry) || expiry <= nowMs;
        });
        const active = currentItems.filter(item => {
          const expiry = Date.parse(String(item.expiresAt || ""));
          return Number.isFinite(expiry) && expiry > nowMs;
        });
        const retentionDays = [7, 14, 30, 90].includes(Number(fileBoxDoc?.retentionDays))
          ? Number(fileBoxDoc.retentionDays)
          : 30;
        const fileBoxItem = {
          ...newFileItem,
          expiresAt: new Date(nowMs + retentionDays * 86400000).toISOString(),
          retentionDays
        };
        retained = retainFileBoxItems([fileBoxItem, ...active]);
        const retainedPaths = new Set(retained.map(item => String(item.objectPath || "")).filter(Boolean));
        evicted = [
          ...expired,
          ...active.filter(item => item.objectPath && !retainedPaths.has(String(item.objectPath)))
        ];
        const { __updateTime: updateTime } = fileBoxDoc || {};
        try {
          await firestoreCommit([{
            path: "fileBox/" + String(user.uid),
            data: {
              uid: String(user.uid),
              items: retained,
              retentionDays,
              updatedAt: new Date()
            },
            ...(updateTime ? { updateTime } : { create: true })
          }]);
          lastFileBoxConflict = null;
          break;
        } catch (error) {
          lastFileBoxConflict = error;
          retained = null;
        }
      }
      if (!retained) throw lastFileBoxConflict || new Error("generated_file_box_conflict");
      for (const ev of evicted) {
        if (ev.objectPath && String(ev.objectPath) !== objectPath) {
          await deleteSupabaseStorageObject(ev.bucket || bucket, String(ev.objectPath)).catch(() => {});
        }
      }
    } catch (error) {
      await Promise.all([
        firestoreDelete("mediaObjects/" + id).catch(() => {}),
        firestoreDelete("generatedImages/" + id).catch(() => {}),
        deleteSupabaseStorageObject(bucket, objectPath).catch(() => {})
      ]);
      console.warn("generated_image_metadata_write_failed:", error?.message);
    }
  }
  return {
    bucket: uploaded ? bucket : null,
    path: uploaded ? objectPath : null,
    signedUrl: uploaded?.signedUrl || null,
    expiresIn: uploaded?.expiresIn || null,
    byteSize: bytes.byteLength
  };
}
async function openai(env,path,init={}) {
  const r = await fetch("https://api.openai.com/v1" + path, {
    ...init,
    signal: init.signal || AbortSignal.timeout(60000),
    headers: { Authorization: "Bearer " + String(env.OPENAI_API_KEY || ""), ...(init.headers || {}) }
  });
  const raw = await r.text();
  let body = {};
  try { body = raw ? JSON.parse(raw) : {}; } catch {}
  if (!r.ok) {
    const status = Number(r.status) || 502;
    throw Object.assign(new Error("OpenAI HTTP " + status + ":" + String(body.error?.message || raw).slice(0, 700)), {
      httpStatus: status === 429 ? 429 : 502,
      safeError: "provider_unavailable",
      providerStatus: status
    });
  }
  return body;
}
export async function generateImageNative(env, user, b, charge, commit, reverse, trustedCreditCost = null, tokenPricing = null, settle = null) {
  const prompt = String(b.prompt || b.message || "").trim().slice(0, 12_000);
  if (!prompt) throw new Error("image_prompt_required");
  const model = resolveAllowedOpenAIImageModel(b.model);
  const size = resolveImageSize(b.size);
  const quality = resolveImageQuality(b.quality);
  const dailyFree = await enforceFreeDailyImageGeneration(user.uid);
  let reservation;
  let storedMedia = null;
  let generationId = null;
  try {
    reservation = await charge(user.uid, dailyFree ? 1 : Math.max(0.00001, Number(trustedCreditCost ?? 0)), "image_generation", user);
  } catch (error) {
    if (dailyFree && (error?.safeError === "out_of_credits" || Number(error?.httpStatus) === 402)) {
      throw Object.assign(new Error("You’ve used your free credit for today. Your free credit refreshes tomorrow. Buy credits to continue."), { httpStatus: 402, safeError: "daily_free_credit_used" });
    }
    throw error;
  }
  try {
    const response = await openai(env, "/images/generations", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ model, prompt, size, quality, ...(b.response_format ? { response_format: b.response_format } : {}) })
    });
    const item = response.data?.[0];
    let b64 = item?.b64_json;
    if (!b64 && item?.url) {
      try {
        const imgRes = await fetch(item.url);
        if (imgRes.ok) {
          const buf = await imgRes.arrayBuffer();
          const imgBytes = new Uint8Array(buf);
          let binary = "";
          for (let i = 0; i < imgBytes.length; i++) binary += String.fromCharCode(imgBytes[i]);
          b64 = btoa(binary);
        }
      } catch (fetchErr) {
        console.warn("fetch_image_url_failed:", fetchErr?.message);
      }
    }
    const usage = normalizeImageUsage(response.usage);
    if (!b64) throw new Error("image_generation_returned_no_image");
    validateGeneratedImageBase64(b64);
    const chargeCovered = reservation?.planCovered === true || reservation?.adminUnlimited === true || !reservation?.reservationId;
    let finalCredits = 0;
    if (!chargeCovered) {
      const activeUsage = usage || fallbackImageUsage(prompt, size);
      if (tokenPricing) {
        const priced = calculateTokenCost({
          usage: {
            inputTokens: activeUsage.inputTokens, outputTokens: activeUsage.outputTokens,
            inputImageTokens: activeUsage.inputImageTokens, cachedInputImageTokens: activeUsage.cachedInputImageTokens, cachedInputTokens: activeUsage.cachedInputTokens, outputImageTokens: activeUsage.outputImageTokens
          },
          pricing: tokenPricing
        });
        finalCredits = Number(priced.customerCredits || 0);
      } else {
        finalCredits = Math.max(0, Number(trustedCreditCost ?? 0));
      }
    }
    const id = crypto.randomUUID();
    generationId = id;
    storedMedia = await persistGeneratedImage(user, b64, id, prompt, "generate");
    const media = storedMedia;
    await firestoreCreate("imageGenerationJobs/" + id, {
      uid: user.uid, jobId: id, provider: "openai", modelId: model, status: "completed",
      prompt, size, quality, creditsCharged: finalCredits,
      billingUnit: "image", billingOperation: String(b.billingOperation || "image.generate"),
      ...(media.bucket ? { storageBucket: media.bucket, storagePath: media.path, mediaUrlExpiresIn: media.expiresIn } : {}),
      createdAt: new Date(), updatedAt: new Date(),
      ...(media.signedUrl ? { imageUrl: media.signedUrl } : {})
    }).catch(err => console.warn("image_job_create_failed:", err?.message));
    if (typeof settle === "function") await settle(user.uid, reservation.reservationId, finalCredits, "openai");
    else await commit(user.uid, reservation.reservationId, "openai");
    const dimensions = /^([0-9]+)x([0-9]+)$/.exec(size);
    return {
      status: "completed", providerId: "openai", modelId: model,
      requestId: id, generationId: id, imageBase64: b64,
      imageUrl: media.signedUrl, displayUrl: media.signedUrl,
      storageBucket: media.bucket, storagePath: media.path,
      contentType: "image/png", byteSize: media.byteSize,
      ...(dimensions ? { width: Number(dimensions[1]), height: Number(dimensions[2]) } : {}),
      mediaUrlExpiresIn: media.expiresIn, creditsCharged: finalCredits, ...(usage ? { usage } : {})
    };
  } catch (error) {
    if (storedMedia?.bucket && storedMedia?.path && generationId) {
      await Promise.all([
        deleteSupabaseStorageObject(storedMedia.bucket, storedMedia.path).catch(() => {}),
        firestoreDelete("mediaObjects/" + generationId).catch(() => {}),
        firestoreDelete("generatedImages/" + generationId).catch(() => {}),
        firestoreDelete("imageGenerationJobs/" + generationId).catch(() => {})
      ]);
    }
    await reverse(user.uid, reservation.reservationId);
    throw error;
  }
}
export async function editImageNative(env,user,b,charge,commit,reverse,trustedCreditCost=null,tokenPricing=null,settle=null){
  const prompt=String(b.prompt||"").trim().slice(0,12000);
  const encoded=String(b.imageBase64||"").trim();
  const requestedMime=String(b.mimeType||"image/png").trim().toLowerCase();
  const mimeType=requestedMime==="image/jpg"?"image/jpeg":requestedMime;
  const extensions={"image/png":"png","image/jpeg":"jpg","image/webp":"webp"};
  const model = resolveAllowedOpenAIImageModel(b.model);
  const size = resolveImageSize(b.size);
  const quality = resolveImageQuality(b.quality);
  if(!prompt)throw new Error("image_edit_prompt_required");
  if(!encoded)throw new Error("image_edit_input_required");
  if(!extensions[mimeType]) throw Object.assign(new Error("image_edit_type_unsupported"), { httpStatus: 415 });
  // Bound decoded-image memory use before allocating the binary buffer.
  if(encoded.length > 12000000) throw Object.assign(new Error("image_edit_input_too_large"), { httpStatus: 413 });
  const dailyFree=await enforceFreeDailyImageGeneration(user.uid);
  let reservation;
  let storedMedia = null;
  let generationId = null;
  try {
    reservation=await charge(user.uid,dailyFree?1:Math.max(0.00001,Number(trustedCreditCost??0)),"image_edit",user);
  } catch (error) {
    if (dailyFree && (error?.safeError === "out_of_credits" || Number(error?.httpStatus) === 402)) {
      throw Object.assign(new Error("You’ve used your free credit for today. Your free credit refreshes tomorrow. Buy credits to continue."), { httpStatus: 402, safeError: "daily_free_credit_used" });
    }
    throw error;
  }
  try {
    const binary=atob(encoded);
    const bytes=new Uint8Array(binary.length);
    for(let i=0;i<binary.length;i++)bytes[i]=binary.charCodeAt(i);
    const form=new FormData();
    form.append("model",model);
    form.append("prompt",prompt);
    form.append("size",size);
    form.append("quality",quality);
    form.append("image",new Blob([bytes],{type:mimeType}),"bq-sqwad-ai-image."+extensions[mimeType]);
    const z=await openai(env,"/images/edits",{method:"POST",body:form});
    const x=z.data?.[0];
    let editB64 = x?.b64_json;
    if (!editB64 && x?.url) {
      try {
        const imgRes = await fetch(x.url);
        if (imgRes.ok) {
          const buf = await imgRes.arrayBuffer();
          const imgBytes = new Uint8Array(buf);
          let binary = "";
          for (let i = 0; i < imgBytes.length; i++) binary += String.fromCharCode(imgBytes[i]);
          editB64 = btoa(binary);
        }
      } catch (err) {
        console.warn("fetch_image_url_failed:", err?.message);
      }
    }
    const usage = normalizeImageUsage(z.usage);
    if(!editB64)throw new Error("image_edit_returned_no_image");
    validateGeneratedImageBase64(editB64);
    const chargeCovered=reservation?.planCovered===true||reservation?.adminUnlimited===true||!reservation?.reservationId;
    let finalCredits=0;
    if(!chargeCovered){
      const activeUsage = usage || fallbackImageUsage(prompt, size);
      if (tokenPricing) {
        const priced=calculateTokenCost({usage:{inputTokens:activeUsage.inputTokens,outputTokens:activeUsage.outputTokens,inputImageTokens:activeUsage.inputImageTokens,cachedInputImageTokens:activeUsage.cachedInputImageTokens,cachedInputTokens:activeUsage.cachedInputTokens,outputImageTokens:activeUsage.outputImageTokens},pricing:tokenPricing});
        finalCredits=Number(priced.customerCredits||0);
      } else {
        finalCredits = Math.max(0, Number(trustedCreditCost ?? 0));
      }
    }
    const id=crypto.randomUUID();
    generationId=id;
    storedMedia=await persistGeneratedImage(user,editB64,id,prompt,"edit");
    const media=storedMedia;
    await firestoreCreate("imageGenerationJobs/"+id,{uid:user.uid,jobId:id,provider:"openai",modelId:model,status:"completed",prompt,operation:"edit",creditsCharged:finalCredits,...(media.bucket ? {storageBucket:media.bucket,storagePath:media.path,mediaUrlExpiresIn:media.expiresIn} : {}),createdAt:new Date(),updatedAt:new Date(),...(media.signedUrl ? {imageUrl:media.signedUrl} : {})}).catch(err => console.warn("image_job_create_failed:", err?.message));
    if(typeof settle==="function")await settle(user.uid,reservation.reservationId,finalCredits,"openai");
    else await commit(user.uid,reservation.reservationId,"openai");
    const dimensions=/^([0-9]+)x([0-9]+)$/.exec(size);
    return {status:"completed",providerId:"openai",modelId:model,requestId:id,generationId:id,imageBase64:editB64,imageUrl:media.signedUrl,displayUrl:media.signedUrl,storageBucket:media.bucket,storagePath:media.path,contentType:"image/png",byteSize:bytes.byteLength,...(dimensions?{width:Number(dimensions[1]),height:Number(dimensions[2])}:{}),mediaUrlExpiresIn:media.expiresIn,creditsCharged:finalCredits,...(usage?{usage}:{})};
  } catch(e) {
    if (storedMedia?.bucket && storedMedia?.path && generationId) {
      await Promise.all([
        deleteSupabaseStorageObject(storedMedia.bucket, storedMedia.path).catch(() => {}),
        firestoreDelete("mediaObjects/" + generationId).catch(() => {}),
        firestoreDelete("generatedImages/" + generationId).catch(() => {}),
        firestoreDelete("imageGenerationJobs/" + generationId).catch(() => {})
      ]);
    }
    await reverse(user.uid,reservation.reservationId);
    throw e;
  }
}
