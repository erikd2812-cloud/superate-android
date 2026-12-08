import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

function reply(body:Record<string,unknown>,status=200){
  return Response.json(body,{status,headers:{"Cache-Control":"no-store, max-age=0","Pragma":"no-cache","X-Content-Type-Options":"nosniff"}});
}
Deno.serve(async(req:Request)=>{
  if(req.method!=="POST")return reply({error:"METHOD_NOT_ALLOWED"},405);
  const authorization=req.headers.get("authorization");
  if(!authorization?.startsWith("Bearer "))return reply({error:"UNAUTHORIZED"},401);
  const url=Deno.env.get("SUPABASE_URL"),anon=Deno.env.get("SUPABASE_ANON_KEY"),service=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if(!url||!anon||!service)return reply({error:"SERVICE_UNAVAILABLE"},503);
  const userClient=createClient(url,anon,{global:{headers:{Authorization:authorization}},auth:{persistSession:false,autoRefreshToken:false}});
  const admin=createClient(url,service,{auth:{persistSession:false,autoRefreshToken:false}});
  const {data:{user:actor},error:authError}=await userClient.auth.getUser();
  if(authError||!actor)return reply({error:"UNAUTHORIZED"},401);
  const {data:actorRow,error:actorError}=await admin.from("user_access").select("status,admin_role").eq("user_id",actor.id).maybeSingle();
  if(actorError||actorRow?.status!=="approved"||actorRow?.admin_role!=="PRIMARY_ADMIN")return reply({error:"FORBIDDEN"},403);
  let payload:any={};try{payload=await req.json();}catch{return reply({error:"INVALID_REQUEST"},400);}
  const targetId=String(payload.user_id??"");
  if(!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(targetId))return reply({error:"INVALID_TARGET"},400);
  const {error:permissionError}=await userClient.rpc("admin_get_user_profile_detail",{p_user_id:targetId});
  if(permissionError)return reply({error:"FORBIDDEN"},403);
  const {data:target,error:targetError}=await admin.auth.admin.getUserById(targetId);
  if(targetError||!target.user)return reply({error:"USER_NOT_FOUND"},404);
  const random=crypto.getRandomValues(new Uint8Array(28));
  const temporaryPassword="Sa!"+Array.from(random,b=>b.toString(16).padStart(2,"0")).join("")+"a9";
  const {error:updateError}=await admin.auth.admin.updateUserById(targetId,{
    password:temporaryPassword,
    app_metadata:{...(target.user.app_metadata??{}),force_password_change:true}
  });
  if(updateError)return reply({error:"PASSWORD_RESET_FAILED",message:updateError.message},400);
  const {error:auditError}=await admin.rpc("admin_record_password_reset",{p_actor_user_id:actor.id,p_target_user_id:targetId});
  return reply({temporary_password:temporaryPassword,audit_warning:Boolean(auditError)});
});
