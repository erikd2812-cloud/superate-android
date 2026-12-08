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
  const {data:{user},error:authError}=await userClient.auth.getUser();
  if(authError||!user)return reply({error:"UNAUTHORIZED"},401);
  let payload:any={};try{payload=await req.json();}catch{return reply({error:"INVALID_REQUEST"},400);}
  const password=String(payload.new_password??"");
  if(password.length<8||password.length>128)return reply({error:"INVALID_PASSWORD"},400);
  const {data:stored,error:storedError}=await admin.auth.admin.getUserById(user.id);
  if(storedError||!stored.user)return reply({error:"USER_NOT_FOUND"},404);
  if(stored.user.app_metadata?.force_password_change!==true)return reply({error:"PASSWORD_CHANGE_NOT_REQUIRED"},409);
  const {error:updateError}=await admin.auth.admin.updateUserById(user.id,{
    password,
    app_metadata:{...(stored.user.app_metadata??{}),force_password_change:false}
  });
  if(updateError)return reply({error:"PASSWORD_UPDATE_FAILED",message:updateError.message},400);
  return reply({ok:true});
});
