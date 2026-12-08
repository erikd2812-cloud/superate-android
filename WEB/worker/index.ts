import type { ApiErrorCode, ApiHealthResponse } from "../shared/contracts";

interface Env {
  SUPABASE_URL: string;
  SUPABASE_ANON_KEY: string;
  SUPABASE_SERVICE_ROLE_KEY: string;
  SESSION_ENCRYPTION_KEY: string;
  ASSETS: { fetch(request:Request):Promise<Response> };
}
interface WebSession {
  accessToken: string; refreshToken: string; expiresAt: number;
  userId: string; sessionId: string; deviceId: string;
}
const COOKIE = "__Host-superate_session";
const ADMIN_RPCS = new Set([
  "admin_accredit_specialty","admin_get_user_audit_history","admin_get_user_profile_detail",
  "admin_list_accreditations","admin_list_audit_events","admin_list_badge_resources",
  "admin_list_chat_messages","admin_list_device_sessions","admin_list_feedback",
  "admin_list_registration_history","admin_list_specialty_requests","admin_publish_announcement",
  "admin_report_summary","admin_revoke_accreditation","admin_revoke_device_session",
  "admin_update_feedback","admin_update_user_profile","admin_delete_notification","admin_assign_community_badge","admin_revoke_community_badge","review_specialty_request",
  "review_user_access","review_user_access_v2","set_user_access_status","set_user_access_status_v2","chat_set_message_flags","chat_set_restriction",
  "list_pending_specialty_requests"
]);
const USER_RPCS = new Set([
  "submit_specialty_request","submit_specialty_requests","chat_list_messages","chat_send_message",
  "chat_edit_message","chat_delete_message","chat_toggle_reaction","chat_mark_read",
  "chat_unread_count","list_my_notifications","count_my_unread_notifications",
  "mark_notification_read","mark_all_notifications_read","submit_app_feedback",
  "touch_device_session","revoke_current_device_session","set_my_public_name","set_my_username"
]);

const headers = { "content-type":"application/json; charset=utf-8", "cache-control":"no-store, max-age=0", "x-content-type-options":"nosniff", "referrer-policy":"no-referrer" };
function json(body: unknown, status=200, extra: Record<string,string>={}): Response {
  return Response.json(body,{status,headers:{...headers,...extra}});
}
function fail(code: ApiErrorCode, message: string, status: number): Response {
  return json({error:code,message},status);
}
function cookieValue(request: Request): string | null {
  return request.headers.get("Cookie")?.split(";").map(x=>x.trim()).find(x=>x.startsWith(COOKIE+"="))?.slice(COOKIE.length+1) ?? null;
}
function b64(bytes: Uint8Array): string { return btoa(String.fromCharCode(...bytes)).replace(/\+/g,"-").replace(/\//g,"_").replace(/=+$/g,""); }
function unb64(value: string): Uint8Array {
  const raw=atob(value.replace(/-/g,"+").replace(/_/g,"/")+"===".slice((value.length+3)%4));
  return Uint8Array.from(raw,c=>c.charCodeAt(0));
}
async function cryptoKey(env: Env): Promise<CryptoKey> {
  const configured=env.SESSION_ENCRYPTION_KEY.trim();
  // Accept the documented 64-character hexadecimal key; retain base64url support for older deployments.
  const raw=/^[0-9a-fA-F]{64}$/.test(configured)
    ? Uint8Array.from(configured.match(/.{2}/g)!,byte=>parseInt(byte,16))
    : unb64(configured);
  if(raw.length!==32) throw new Error("SESSION_ENCRYPTION_KEY must be 32 bytes (64 hex characters or base64url)");
  return crypto.subtle.importKey("raw",raw,{name:"AES-GCM"},false,["encrypt","decrypt"]);
}
async function seal(value: WebSession, env: Env): Promise<string> {
  const iv=crypto.getRandomValues(new Uint8Array(12));
  const encrypted=await crypto.subtle.encrypt({name:"AES-GCM",iv},await cryptoKey(env),new TextEncoder().encode(JSON.stringify(value)));
  const joined=new Uint8Array(iv.length+encrypted.byteLength); joined.set(iv); joined.set(new Uint8Array(encrypted),iv.length);
  return b64(joined);
}
async function unseal(value: string, env: Env): Promise<WebSession | null> {
  try {
    const bytes=unb64(value); const iv=bytes.slice(0,12);
    const plain=await crypto.subtle.decrypt({name:"AES-GCM",iv},await cryptoKey(env),bytes.slice(12));
    const data=JSON.parse(new TextDecoder().decode(plain)) as WebSession;
    if(!data.accessToken||!data.refreshToken||!data.userId||!data.sessionId||!data.deviceId) return null;
    return data;
  } catch { return null; }
}
function setCookie(value: string): string {
  return `${COOKIE}=${value}; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=2592000`;
}
const clearCookie=`${COOKIE}=; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=0`;
async function withSession(response:Response,session:WebSession,env:Env):Promise<Response>{
  const value=await seal(session,env);
  const responseHeaders=new Headers(response.headers);
  responseHeaders.set("set-cookie",`${COOKIE}=${value}; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=2592000`);
  return new Response(response.body,{status:response.status,statusText:response.statusText,headers:responseHeaders});
}

async function sb(env: Env, path: string, init: RequestInit={}, token?: string, service=false): Promise<Response> {
  const key=service?env.SUPABASE_SERVICE_ROLE_KEY:env.SUPABASE_ANON_KEY;
  return fetch(env.SUPABASE_URL.replace(/\/$/,"")+path,{
    ...init,headers:{apikey:key,authorization:`Bearer ${token??key}`,accept:"application/json",...(init.body?{"content-type":"application/json"}:{}),...init.headers}
  });
}
async function sbJson(env: Env,path: string,init: RequestInit={},token?:string,service=false): Promise<any> {
  const response=await sb(env,path,init,token,service);
  const body=await response.text();
  if(!response.ok) throw new Error(`Supabase ${response.status}: ${body.slice(0,500)}`);
  return body?JSON.parse(body):null;
}
async function rpc(env:Env,name:string,args:Record<string,unknown>,session:WebSession):Promise<any>{
  return sbJson(env,`/rest/v1/rpc/${name}`,{method:"POST",body:JSON.stringify(args)},session.accessToken);
}
async function refresh(session:WebSession,env:Env):Promise<WebSession>{
  if(session.expiresAt>Date.now()/1000+90) return session;
  const result=await sbJson(env,"/auth/v1/token?grant_type=refresh_token",{method:"POST",body:JSON.stringify({refresh_token:session.refreshToken})});
  return {...session,accessToken:result.access_token,refreshToken:result.refresh_token??session.refreshToken,expiresAt:Math.floor(Date.now()/1000)+Number(result.expires_in??3600)};
}
async function current(request:Request,env:Env):Promise<{session:WebSession;user:any}|null>{
  const raw=cookieValue(request); if(!raw) return null;
  let session=await unseal(raw,env); if(!session) return null;
  session=await refresh(session,env);
  const identity=await sb(env,"/auth/v1/user",{},session.accessToken);
  if(!identity.ok) return null;
  const authUser=await identity.json() as any;
  if(authUser.id!==session.userId) return null;
  const forcePasswordChange=authUser.app_metadata?.force_password_change===true;
  let access:any;
  if(forcePasswordChange){
    const [accessRows,deviceRows]=await Promise.all([
      sbJson(env,`/rest/v1/user_access?select=status,admin_role,authorization_version,username,display_name,public_name,email&user_id=eq.${encodeURIComponent(authUser.id)}&limit=1`,{},undefined,true),
      sbJson(env,`/rest/v1/app_device_sessions?select=session_id,device_id,revoked_at,authorization_version&user_id=eq.${encodeURIComponent(authUser.id)}&session_id=eq.${encodeURIComponent(session.sessionId)}&limit=1`,{},undefined,true)
    ]);
    access=accessRows?.[0];
    const device=deviceRows?.[0];
    if(!access||access.status!=="approved"||!device||device.device_id!==session.deviceId||device.revoked_at||
      Number(device.authorization_version)!==Number(access.authorization_version)) return null;
  }else{
    try{await rpc(env,"touch_device_session",{p_session_id:session.sessionId},session);}
    catch(error){const detail=error instanceof Error?error.message:"";if(/DEVICE_SESSION_REVOKED|revoked|no está aprobada|no está autorizado/i.test(detail))return null;throw error;}
    const accessRows=await sbJson(env,`/rest/v1/user_access?select=status,admin_role,authorization_version,username,display_name,public_name,email&user_id=eq.${encodeURIComponent(authUser.id)}&limit=1`,{},session.accessToken);
    access=accessRows?.[0]; if(!access||access.status!=="approved") return null;
    const sessions=await rpc(env,"list_device_sessions",{},session);
    const active=Array.isArray(sessions)&&sessions.some((row:any)=>row.session_id===session!.sessionId&&row.device_id===session!.deviceId&&!row.revoked_at&&Number(row.authorization_version)===Number(access.authorization_version));
    if(!active) return null;
  }
  return {session,user:{id:authUser.id,username:access.username??"",displayName:access.public_name??access.display_name??"",isAdmin:access.admin_role==="PRIMARY_ADMIN",email:access.email??"",forcePasswordChange}};
}
function requireSameOrigin(request:Request):boolean {
  const origin=request.headers.get("origin");
  return !origin || origin===new URL(request.url).origin;
}
async function login(request:Request,env:Env):Promise<Response>{
  const payload=await request.json() as any;
  const clientIp=request.headers.get("cf-connecting-ip")??request.headers.get("x-forwarded-for")??"";
  const response=await sb(env,"/functions/v1/username-login",{method:"POST",body:JSON.stringify({username:String(payload.username??""),password:String(payload.password??"")}),headers:{"x-forwarded-for":clientIp}});
  const result=await response.json().catch(()=>({}));
  if(!response.ok){if(response.status===429)return fail("rate_limited","Demasiados intentos. Espera un minuto antes de volver a intentarlo.",429);if(response.status===401)return fail("unauthenticated","Usuario, contraseña o autorización incorrectos. Si acabas de registrarte, espera la aprobación.",401);return fail("internal_error","El servicio de autenticación no está disponible temporalmente.",response.status);}
  const accessToken=String(result.access_token??""); const refreshToken=String(result.refresh_token??"");
  if(!accessToken||!refreshToken) return fail("internal_error","El servicio de acceso devolvió una sesión incompleta.",502);
  const identity=await sb(env,"/auth/v1/user",{},accessToken);
  if(!identity.ok) return fail("unauthenticated","No se pudo verificar la identidad.",401);
  const user=await identity.json();
  const session:WebSession={accessToken,refreshToken,expiresAt:Math.floor(Date.now()/1000)+Number(result.expires_in??3600),userId:user.id,sessionId:crypto.randomUUID(),deviceId:crypto.randomUUID()};
  try {
    await rpc(env,"refresh_expired_own_suspension",{},session);
    const rows=await rpc(env,"register_device_session",{p_session_id:session.sessionId,p_device_id:session.deviceId,p_device_label:"Navegador Web"},session);
    if(!Array.isArray(rows)||rows[0]?.session_id!==session.sessionId) throw new Error("No se pudo registrar la sesión del navegador.");
    const access=await sbJson(env,`/rest/v1/user_access?select=status&user_id=eq.${encodeURIComponent(user.id)}&limit=1`,{},accessToken);
    if(access?.[0]?.status!=="approved") throw new Error("La cuenta todavía no está aprobada.");
  } catch(error) {
    try{await rpc(env,"revoke_device_session",{p_session_id:session.sessionId},session);}catch{}
    try{await sb(env,"/auth/v1/logout",{method:"POST"},accessToken);}catch{}
    return fail("unauthenticated",error instanceof Error?error.message:"No se pudo autorizar el navegador.",403);
  }
  return json({authenticated:true},200,{"set-cookie":`${COOKIE}=${await seal(session,env)}; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=2592000`});
}
async function handle(request:Request,env:Env):Promise<Response>{
  const url=new URL(request.url); const path=url.pathname;
  if(path==="/api/health"&&request.method==="GET"){
    const configured=Boolean(env.SUPABASE_URL&&env.SUPABASE_ANON_KEY&&env.SUPABASE_SERVICE_ROLE_KEY&&env.SESSION_ENCRYPTION_KEY);
    if(!configured){
      const h:ApiHealthResponse={service:"superate-web-api",status:"needs_configuration",phase:"2-B",checks:{auth:"not_checked",database:"not_checked"}};
      return json(h);
    }
    const probe=async(promise:Promise<Response>):Promise<boolean>=>{
      try{const response=await promise;await response.body?.cancel();return response.ok;}catch{return false;}
    };
    const [authOk,databaseOk]=await Promise.all([
      probe(sb(env,"/auth/v1/settings",{signal:AbortSignal.timeout(4000)})),
      probe(sb(env,"/rest/v1/user_access?select=user_id&limit=0",{signal:AbortSignal.timeout(4000)},undefined,true))
    ]);
    const h:ApiHealthResponse={service:"superate-web-api",status:authOk&&databaseOk?"ready":"degraded",phase:"2-B",checks:{auth:authOk?"available":"unavailable",database:databaseOk?"available":"unavailable"}};
    return json(h);
  }
  if(!path.startsWith("/api/")){const asset=await env.ASSETS.fetch(request);const assetHeaders=new Headers(asset.headers);assetHeaders.set("x-content-type-options","nosniff");assetHeaders.set("referrer-policy","strict-origin-when-cross-origin");return new Response(asset.body,{status:asset.status,statusText:asset.statusText,headers:assetHeaders});}
  if(!requireSameOrigin(request)) return fail("unauthenticated","Origen no permitido.",403);
  if(path==="/api/auth/login"&&request.method==="POST") return login(request,env);
  if(path==="/api/auth/register"&&request.method==="POST"){
    const p=await request.json() as any; const fullName=String(p.fullName??"").trim(),username=String(p.username??"").trim().toLowerCase(),email=String(p.email??"").trim().toLowerCase(),password=String(p.password??"");
    if(fullName.length<2||!/^[a-z0-9_]{3,20}$/.test(username)||!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)||password.length<8) return fail("invalid_request","Revisa nombre, usuario, correo y contraseña.",400);
    const redirect=encodeURIComponent(new URL("/auth/confirm",url.origin).toString());
    const result=await sb(env,`/auth/v1/signup?redirect_to=${redirect}`,{method:"POST",body:JSON.stringify({email,password,data:{name:fullName,public_name:fullName,username}})});
    const signupBody=await result.json().catch(()=>({})) as any;
    if(!result.ok)return json({message:signupBody.msg??signupBody.message??"No se pudo completar el registro."},result.status);
    return json({message:"Registro recibido. Confirma tu correo y espera la aprobación administrativa."},result.status);
  }
  if(path==="/api/auth/recovery"&&request.method==="POST"){
    const p=await request.json() as any;const identifier=String(p.identifier??"").trim().toLowerCase();
    const generic={message:"Si la cuenta existe y está habilitada, recibirás instrucciones para recuperar el acceso."};
    if(identifier.length<3||identifier.length>254)return json(generic);
    const ip=request.headers.get("cf-connecting-ip")??request.headers.get("x-forwarded-for")?.split(",")[0]?.trim()??"unknown";
    const hash=async(value:string)=>{const digest=await crypto.subtle.digest("SHA-256",new TextEncoder().encode(value));return Array.from(new Uint8Array(digest),b=>b.toString(16).padStart(2,"0")).join("");};
    try{
      const [ipHash,idHash]=await Promise.all([hash("username-recovery-ip:"+ip.trim().toLowerCase()),hash("username-recovery-identifier:"+identifier)]);
      const limits=await Promise.all([
        sbJson(env,"/rest/v1/rpc/consume_auth_rate_limit",{method:"POST",body:JSON.stringify({p_scope:"username-recovery-ip",p_key_hash:ipHash,p_max_attempts:5,p_window_seconds:60})},undefined,true),
        sbJson(env,"/rest/v1/rpc/consume_auth_rate_limit",{method:"POST",body:JSON.stringify({p_scope:"username-recovery-identifier",p_key_hash:idHash,p_max_attempts:3,p_window_seconds:60})},undefined,true)
      ]);
      if(limits.some(x=>x!==true))return json(generic);
      let lookup:string;
      if(identifier.includes("@")){
        if(!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(identifier))return json(generic);
        lookup=`/rest/v1/user_access?select=email,status&email=eq.${encodeURIComponent(identifier)}&limit=1`;
      }else{
        if(!/^[a-z0-9_]{3,20}$/.test(identifier))return json(generic);
        lookup=`/rest/v1/user_access?select=email,status&username=eq.${encodeURIComponent(identifier)}&limit=1`;
      }
      const rows=await sbJson(env,lookup,{},undefined,true);const account=rows?.[0];
      if(account?.email&&account.status==="approved"){
        const redirect=encodeURIComponent(new URL("/auth/recovery",url.origin).toString());
        await sb(env,`/auth/v1/recover?redirect_to=${redirect}`,{method:"POST",body:JSON.stringify({email:account.email})});
      }
      return json(generic);
    }catch(error){console.error("Recovery request failed:",error);return json(generic);}
  }
  if(path==="/api/auth/confirm"&&request.method==="POST"){
    const p=await request.json() as any;const tokenHash=String(p.token_hash??"");
    if(!tokenHash)return fail("invalid_request","El enlace de confirmación no es válido.",400);
    const result=await sb(env,"/auth/v1/verify",{method:"POST",body:JSON.stringify({token_hash:tokenHash,type:"email"})});
    if(!result.ok)return json(await result.json().catch(()=>({error:"No se pudo confirmar el correo."})),result.status);
    return json({confirmed:true});
  }
  if(path==="/api/auth/password"&&request.method==="POST"){
    const p=await request.json() as any;const password=String(p.password??"");
    if(password.length<8)return fail("invalid_request","La nueva contraseña debe tener al menos 8 caracteres.",400);
    const raw=cookieValue(request);
    const stored=raw?await unseal(raw,env):null;
    if(stored){
      const active=await refresh(stored,env);
      const identity=await sb(env,"/auth/v1/user",{},active.accessToken);
      if(identity.ok){
        const account=await identity.json() as any;
        if(account.id===active.userId&&account.app_metadata?.force_password_change===true){
          const changed=await sb(env,"/auth/v1/user",{method:"PUT",body:JSON.stringify({password})},active.accessToken);
          if(!changed.ok)return json(await changed.json().catch(()=>({error:"No se pudo actualizar la contraseña."})),changed.status);
          const adminUser=await sbJson(env,`/auth/v1/admin/users/${encodeURIComponent(account.id)}`,{},undefined,true);
          const metadata={...(adminUser.app_metadata??{}),force_password_change:false};
          await sbJson(env,`/auth/v1/admin/users/${encodeURIComponent(account.id)}`,{method:"PUT",body:JSON.stringify({app_metadata:metadata})},undefined,true);
          return json({ok:true,reauthenticate:true},200,{"set-cookie":clearCookie});
        }
      }
    }
    const token=String(p.access_token??"");
    if(!token)return fail("unauthenticated","La sesión o el enlace de recuperación no son válidos.",401);
    const result=await sb(env,"/auth/v1/user",{method:"PUT",body:JSON.stringify({password})},token);
    return json(result.ok?{ok:true}:await result.json().catch(()=>({error:"No se pudo actualizar la contraseña."})),result.status);
  }
  if(path==="/api/auth/session"&&request.method==="GET"){
    try {const auth=await current(request,env); if(!auth) return json({authenticated:false},200,{"set-cookie":clearCookie}); return await withSession(json({authenticated:true,user:auth.user}),auth.session,env);}
    catch{return json({authenticated:false},200,{"set-cookie":clearCookie});}
  }
  if(path==="/api/auth/logout"&&request.method==="POST"){
    const raw=cookieValue(request); const session=raw?await unseal(raw,env):null;
    if(session){try{await rpc(env,"revoke_device_session",{p_session_id:session.sessionId},session);}catch{} await sb(env,"/auth/v1/logout",{method:"POST"},session.accessToken);}
    return json({ok:true},200,{"set-cookie":clearCookie});
  }

  if(path==="/api/mobile/admin-reset-user-password"&&request.method==="POST"){
    const bearer=request.headers.get("authorization")??"";
    const token=bearer.match(/^Bearer\s+(.+)$/i)?.[1]??"";
    if(!token)return fail("unauthenticated","La sesión no es válida.",401);
    const actor=await sbJson(env,"/auth/v1/user",{},token).catch(()=>null);
    if(!actor?.id)return fail("unauthenticated","La sesión no es válida.",401);
    const actorRows=await sbJson(env,"/rest/v1/user_access?select=status,admin_role&user_id=eq."+encodeURIComponent(actor.id)+"&limit=1",{},undefined,true);
    if(actorRows?.[0]?.status!=="approved"||actorRows?.[0]?.admin_role!=="PRIMARY_ADMIN")return fail("not_found","Recurso no disponible.",404);
    const payload=await request.json() as any;
    const targetId=String(payload.user_id??"");
    if(!/^[0-9a-f-]{36}$/i.test(targetId))return fail("invalid_request","Usuario no válido.",400);
    await sbJson(env,"/rest/v1/rpc/admin_get_user_profile_detail",{method:"POST",body:JSON.stringify({p_user_id:targetId})},token);
    const target=await sbJson(env,"/auth/v1/admin/users/"+encodeURIComponent(targetId),{},undefined,true);
    const random=crypto.getRandomValues(new Uint8Array(28));
    const temporaryPassword="Sa!"+Array.from(random,b=>b.toString(16).padStart(2,"0")).join("")+"a9";
    await sbJson(env,"/auth/v1/admin/users/"+encodeURIComponent(targetId),{
      method:"PUT",
      body:JSON.stringify({password:temporaryPassword,app_metadata:{...(target.app_metadata??{}),force_password_change:true}})
    },undefined,true);
    let auditWarning=false;
    try{
      await sbJson(env,"/rest/v1/rpc/admin_record_password_reset",{
        method:"POST",body:JSON.stringify({p_actor_user_id:actor.id,p_target_user_id:targetId})
      },undefined,true);
    }catch{auditWarning=true;}
    return json({temporary_password:temporaryPassword,audit_warning:auditWarning});
  }
  if(path==="/api/mobile/complete-forced-password-change"&&request.method==="POST"){
    const bearer=request.headers.get("authorization")??"";
    const token=bearer.match(/^Bearer\s+(.+)$/i)?.[1]??"";
    if(!token)return fail("unauthenticated","La sesión no es válida.",401);
    const identity=await sbJson(env,"/auth/v1/user",{},token).catch(()=>null);
    if(!identity?.id)return fail("unauthenticated","La sesión no es válida.",401);
    const payload=await request.json() as any;
    const password=String(payload.new_password??"");
    if(password.length<8||password.length>128)return fail("invalid_request","La contraseña debe tener entre 8 y 128 caracteres.",400);
    if(identity.app_metadata?.force_password_change!==true)return fail("invalid_request","Esta cuenta no tiene un cambio obligatorio pendiente.",409);
    const adminUser=await sbJson(env,"/auth/v1/admin/users/"+encodeURIComponent(identity.id),{},undefined,true);
    await sbJson(env,"/auth/v1/admin/users/"+encodeURIComponent(identity.id),{
      method:"PUT",
      body:JSON.stringify({password,app_metadata:{...(adminUser.app_metadata??{}),force_password_change:false}})
    },undefined,true);
    return json({ok:true});
  }
  const auth=await current(request,env);
  if(!auth) return json({error:"unauthenticated",message:"Inicia sesión para continuar."},401,{"set-cookie":clearCookie});
  const {session,user}=auth;
  if(user.forcePasswordChange && !["/api/auth/password","/api/auth/logout","/api/auth/session"].includes(path)){
    return fail("unauthenticated","Debes cambiar tu contraseña antes de continuar.",403);
  }
  if(path==="/api/realtime"&&request.headers.get("upgrade")?.toLowerCase()==="websocket"){
    const upstreamUrl=new URL(env.SUPABASE_URL);
    upstreamUrl.protocol=upstreamUrl.protocol==="https:"?"wss:":"ws:";
    upstreamUrl.pathname=upstreamUrl.pathname.replace(/\/$/,"")+"/realtime/v1/websocket";
    upstreamUrl.searchParams.set("apikey",env.SUPABASE_ANON_KEY);
    upstreamUrl.searchParams.set("vsn","1.0.0");
    const upstreamResponse=await fetch(new Request(upstreamUrl.toString(),{headers:{upgrade:"websocket"}}));
    const upstream=(upstreamResponse as any).webSocket as WebSocket|null;
    if(!upstream)return fail("internal_error","No se pudo abrir el canal en tiempo real.",502);
    const pair=new WebSocketPair();const client=pair[0];const server=pair[1];
    server.accept();upstream.accept();
    server.addEventListener("message",(event:MessageEvent)=>{
      try{
        if(typeof event.data==="string"){
          const frame=JSON.parse(event.data);
          if(Array.isArray(frame)&&frame.length===5&&frame[3]==="phx_join"){
            const payload=frame[4]&&typeof frame[4]==="object"?frame[4]:{};
            payload.access_token=session.accessToken;
            frame[4]=payload;
            upstream.send(JSON.stringify(frame));
            return;
          }
        }
        upstream.send(event.data);
      }catch(error){console.error("Realtime client frame failed:",error);}
    });
    upstream.addEventListener("message",(event:MessageEvent)=>{try{server.send(event.data);}catch{}});
    server.addEventListener("close",()=>{try{upstream.close();}catch{}});
    server.addEventListener("error",()=>{try{upstream.close();}catch{}});
    upstream.addEventListener("close",()=>{try{server.close();}catch{}});
    upstream.addEventListener("error",()=>{try{server.close();}catch{}});
    const cookie=await seal(session,env);
    return new Response(null,{status:101,webSocket:client,headers:{"set-cookie":`${COOKIE}=${cookie}; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=2592000`}} as any);
  }

  if(path.startsWith("/api/badges/")&&request.method==="GET"){
    const filename=decodeURIComponent(path.slice("/api/badges/".length));
    if(!/^[A-Z]{2}[0-9]{3}\.jpg$/.test(filename))return fail("not_found","Insignia no encontrada.",404);
    const badge=await fetch(env.SUPABASE_URL.replace(/\/$/,"")+"/storage/v1/object/public/specialty-badges/"+filename);
    if(!badge.ok)return fail("not_found","Insignia no encontrada.",404);
    return await withSession(new Response(badge.body,{status:200,headers:{"content-type":"image/jpeg","cache-control":"private, max-age=3600","x-content-type-options":"nosniff"}}),session,env);
  }
  if(path==="/api/catalog"&&request.method==="GET"){
    const [specialties,categories,prerequisites,accreditations]=await Promise.all([
      sbJson(env,"/rest/v1/specialties?select=id,code,name,category_id,badge_path&order=name.asc",{},session.accessToken),
      sbJson(env,"/rest/v1/specialty_categories?select=id,name,sort_order&order=sort_order.asc",{},session.accessToken),
      sbJson(env,"/rest/v1/specialty_prerequisites?select=specialty_id,prerequisite_specialty_id",{},session.accessToken),
      sbJson(env,`/rest/v1/specialty_accreditations?select=specialty_id&user_id=eq.${encodeURIComponent(user.id)}&revoked_at=is.null`,{},session.accessToken)
    ]);
    const manifestResponse=await sb(env,"/functions/v1/catalog-badge-manifest",{},undefined,true);
    if(!manifestResponse.ok) throw new Error("No se pudo obtener el manifiesto oficial de insignias.");
    const manifest=await manifestResponse.json();
    return await withSession(json({specialties,categories,prerequisites,accreditedIds:accreditations.map((x:any)=>x.specialty_id),badgeBaseUrl:"/api/badges/",manifest}),session,env);
  }
  if(path==="/api/profile/photo"&&["GET","POST","DELETE"].includes(request.method)){
    const response=await fetch(env.SUPABASE_URL.replace(/\/$/,"")+"/functions/v1/profile-photo"+url.search,{
      method:request.method,headers:{authorization:`Bearer ${session.accessToken}`,...(request.headers.get("content-type")?{"content-type":request.headers.get("content-type")!}:{})},
      body:request.method==="GET"?undefined:request.body
    });
    if(request.method==="GET")return await withSession(new Response(response.body,{status:response.status,headers:{...headers,"content-type":response.headers.get("content-type")??"application/octet-stream"}}),session,env);
    const photoResult=await response.json().catch(()=>({})) as any;
    if(!response.ok)return await withSession(json(photoResult,response.status),session,env);
    return await withSession(json({updated:true,deleted:request.method==="DELETE",updated_at:photoResult.updated_at??null},response.status),session,env);
  }
  if(path==="/api/admin/users/profile"&&request.method==="POST"){
    if(!user.isAdmin)return fail("not_found","Recurso no disponible.",404);
    const p=await request.json() as any;
    const targetId=String(p.user_id??"");
    if(!/^[0-9a-f-]{36}$/i.test(targetId))return fail("invalid_request","Usuario no válido.",400);
    const [existing,profileRows]=await Promise.all([
      sbJson(env,`/auth/v1/admin/users/${encodeURIComponent(targetId)}`,{},undefined,true),
      sbJson(env,`/rest/v1/user_access?select=username,email,display_name,public_name,birth_date,country_code,phone_number&user_id=eq.${encodeURIComponent(targetId)}&limit=1`,{},undefined,true)
    ]);
    const current=Array.isArray(profileRows)?profileRows[0]:null;
    if(!current)return fail("not_found","No se encontró el usuario.",404);
    const has=(key:string)=>Object.prototype.hasOwnProperty.call(p,key);
    const raw=(key:string,fallback:any)=>has(key)?p[key]:fallback;
    const username=String(raw("username",current.username??"")).trim().toLowerCase();
    const email=String(raw("email",current.email??existing.email??"")).trim().toLowerCase();
    const fullNameValue=raw("full_name",current.display_name??existing.user_metadata?.full_name??existing.user_metadata?.name??null);
    const publicNameValue=raw("public_name",current.public_name??null);
    const fullName=fullNameValue==null||String(fullNameValue).trim()===""?null:String(fullNameValue).trim();
    const publicName=publicNameValue==null||String(publicNameValue).trim()===""?null:String(publicNameValue).trim();
    const birthDate=raw("birth_date",current.birth_date??null)||null;
    const countryCode=raw("country_code",current.country_code??null)||null;
    const phoneNumber=raw("phone_number",current.phone_number??null)||null;
    if(!/^[a-z0-9_]{3,20}$/.test(username))return fail("invalid_request","El nombre de usuario debe tener entre 3 y 20 caracteres y solo admite letras, números y guion bajo.",400);
    const emailParts=email.split("@");
    if(emailParts.length!==2||!emailParts[0]||!emailParts[1].includes(".")||[...email].some(ch=>ch.charCodeAt(0)<=32))return fail("invalid_request","El correo electrónico no es válido.",400);
    if(fullName!==null&&(fullName.length<2||fullName.length>120))return fail("invalid_request","El nombre completo debe tener entre 2 y 120 caracteres, o dejarse vacío.",400);
    if(publicName!==null&&(publicName.length<2||publicName.length>80))return fail("invalid_request","El nombre público debe tener entre 2 y 80 caracteres, o dejarse vacío.",400);
    const oldMetadata=existing.user_metadata??{};
    const authChanged=(has("email")&&email!==String(existing.email??"").toLowerCase())
      ||(has("username")&&username!==String(current.username??"").toLowerCase())
      ||(has("full_name")&&(fullName??"")!==String(oldMetadata.full_name??oldMetadata.name??""));
    if(authChanged){
      const metadata={...oldMetadata,username};
      if(fullName===null){delete metadata.name;delete metadata.full_name;}
      else{metadata.name=fullName;metadata.full_name=fullName;}
      const authUpdate=await sb(env,`/auth/v1/admin/users/${encodeURIComponent(targetId)}`,{
        method:"PUT",body:JSON.stringify({email,user_metadata:metadata})
      },undefined,true);
      if(!authUpdate.ok)return json(await authUpdate.json().catch(()=>({error:"No se pudo actualizar la cuenta de autenticación."})),authUpdate.status);
    }
    try{
      await sbJson(env,"/rest/v1/rpc/admin_update_user_profile_complete",{
        method:"POST",body:JSON.stringify({
          p_actor_user_id:user.id,p_target_user_id:targetId,p_username:username,p_email:email,
          p_full_name:fullName,p_public_name:publicName,p_birth_date:birthDate,
          p_country_code:countryCode,p_phone_number:phoneNumber
        })
      },undefined,true);
    }catch(error){
      if(authChanged)await sb(env,`/auth/v1/admin/users/${encodeURIComponent(targetId)}`,{
        method:"PUT",body:JSON.stringify({email:existing.email,user_metadata:oldMetadata})
      },undefined,true).catch(()=>undefined);
      throw error;
    }
    return await withSession(json({ok:true}),session,env);
  }
  if(path==="/api/admin/users/password"&&request.method==="POST"){
    if(!user.isAdmin)return fail("not_found","Recurso no disponible.",404);
    const p=await request.json() as any;const targetId=String(p.user_id??"");
    if(!/^[0-9a-f-]{36}$/i.test(targetId))return fail("invalid_request","Usuario no válido.",400);
    const target=await sbJson(env,`/auth/v1/admin/users/${encodeURIComponent(targetId)}`,{},undefined,true);
    const bytes=crypto.getRandomValues(new Uint8Array(24));
    const temporaryPassword="Sa!"+Array.from(bytes,b=>b.toString(16).padStart(2,"0")).join("");
    const appMetadata={...(target.app_metadata??{}),force_password_change:true};
    await sbJson(env,`/auth/v1/admin/users/${encodeURIComponent(targetId)}`,{
      method:"PUT",body:JSON.stringify({password:temporaryPassword,app_metadata:appMetadata})
    },undefined,true);
    let auditWarning=false;
    try{await sbJson(env,"/rest/v1/rpc/admin_record_password_reset",{method:"POST",body:JSON.stringify({p_actor_user_id:user.id,p_target_user_id:targetId})},undefined,true);}
    catch{auditWarning=true;}
    return await withSession(json({temporary_password:temporaryPassword,audit_warning:auditWarning}),session,env);
  }
  if(path==="/api/admin/users/photo"&&["GET","POST","DELETE"].includes(request.method)){
    if(!user.isAdmin)return fail("not_found","Recurso no disponible.",404);
    const targetId=url.searchParams.get("user_id")??"";
    if(!/^[0-9a-f-]{36}$/i.test(targetId))return fail("invalid_request","Usuario no válido.",400);
    const headers=new Headers({authorization:`Bearer ${session.accessToken}`,"x-target-user-id":targetId});
    const mime=request.headers.get("content-type");if(mime)headers.set("content-type",mime);
    const response=await fetch(env.SUPABASE_URL.replace(/\/$/,"")+"/functions/v1/profile-photo",{
      method:request.method,headers,body:request.method==="GET"?undefined:request.body
    });
    if(request.method==="GET")return await withSession(new Response(response.body,{status:response.status,headers:{
      "content-type":response.headers.get("content-type")??"application/octet-stream","cache-control":"private, no-store"
    }}),session,env);
    const data=await response.json().catch(()=>({}));
    return await withSession(json(data,response.status),session,env);
  }
  if(path==="/api/admin/notifications"&&request.method==="GET"){
    if(!user.isAdmin)return fail("not_found","Recurso no disponible.",404);
    const rows=await sbJson(env,"/rest/v1/app_notifications?select=id,recipient_user_id,notification_type,title,body,target_type,target_id,dedupe_key,created_at,read_at&order=created_at.desc&limit=500",{},undefined,true);
    return await withSession(json(rows),session,env);
  }
  if(path==="/api/admin/community-badges"&&request.method==="GET"){
    if(!user.isAdmin)return fail("not_found","Recurso no disponible.",404);
    const [badges,assignments]=await Promise.all([
      sbJson(env,"/rest/v1/community_badges?select=id,name,color&order=name.asc",{},session.accessToken),
      sbJson(env,"/rest/v1/community_user_badges?select=user_id,badge_id,assigned_by,assigned_at&order=assigned_at.desc",{},session.accessToken)
    ]);
    return await withSession(json({badges,assignments}),session,env);
  }
  if(path==="/api/community-badges"&&request.method==="GET"){
    const rows=await sbJson(env,`/rest/v1/community_user_badges?select=badge_id,assigned_at,community_badges(id,name,color)&user_id=eq.${encodeURIComponent(user.id)}&order=assigned_at.desc`,{},session.accessToken);
    return await withSession(json(rows),session,env);
  }
  if(path==="/api/admin/users"&&request.method==="GET"){
    if(!user.isAdmin)return fail("not_found","Recurso no disponible.",404);
    const status=url.searchParams.get("status");
    const filter=status?"&status=eq."+encodeURIComponent(status):"";
    const rows=await sbJson(env,`/rest/v1/user_access?select=user_id,username,email,status,display_name,public_name,birth_date,country_code,phone_number,admin_role,created_at,reviewed_at,admin_review_note,suspended_until,status_reason&order=created_at.desc${filter}`,{},session.accessToken);
    return await withSession(json(rows),session,env);
  }
  if(path==="/api/account"&&request.method==="GET"){
    const rows=await sbJson(env,`/rest/v1/user_access?select=user_id,username,email,display_name,public_name,birth_date,country_code,phone_number,status&user_id=eq.${encodeURIComponent(user.id)}&limit=1`,{},session.accessToken);
    return await withSession(json(rows?.[0]??null),session,env);
  }
  if(path==="/api/requests"&&request.method==="GET"){
    return await withSession(json(await sbJson(env,`/rest/v1/specialty_requests?select=id,specialty_id,status,submitted_at,reviewed_at,review_note&user_id=eq.${encodeURIComponent(user.id)}&order=submitted_at.desc`,{},session.accessToken)),session,env);
  }
  if(path==="/api/accreditations"&&request.method==="GET"){
    return await withSession(json(await sbJson(env,`/rest/v1/specialty_accreditations?select=id,specialty_id,accredited_at,revoked_at,revocation_reason&user_id=eq.${encodeURIComponent(user.id)}&order=accredited_at.desc`,{},session.accessToken)),session,env);
  }
  if(path==="/api/rpc"&&request.method==="POST"){
    const p=await request.json() as any; const name=String(p.name??""); const args=p.args&&typeof p.args==="object"?p.args:{};
    if(!USER_RPCS.has(name)&&!(user.isAdmin&&ADMIN_RPCS.has(name))) return fail("not_found","Operación no permitida.",404);
    return await withSession(json(await rpc(env,name,args,session)),session,env);
  }
  return fail("not_found","El endpoint solicitado no existe.",404);
}
export default { async fetch(request:Request,env:Env):Promise<Response>{
  try{return await handle(request,env);}
  catch(error){console.error("Supérate Web API:",error);return fail("internal_error","No se pudo completar la operación. Inténtalo de nuevo.",500);}
}};