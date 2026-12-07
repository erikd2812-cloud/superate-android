import type {
  ApiErrorResponse, ApiHealthResponse, CatalogResponse, RpcRequest, SessionResponse
} from "../shared/contracts";

export class ApiError extends Error {
  readonly status:number; readonly code:ApiErrorResponse["error"];
  constructor(status:number,payload:ApiErrorResponse){super(payload.message);this.name="ApiError";this.status=status;this.code=payload.error;}
}
async function request<T>(path:string,init?:RequestInit):Promise<T>{
  const response=await fetch(path,{...init,headers:{accept:"application/json",...init?.headers},credentials:"same-origin",cache:"no-store"});
  const payload:unknown=await response.json().catch(()=>null);
  if(!response.ok){
    const error=payload as Partial<ApiErrorResponse>|null;
    throw new ApiError(response.status,{error:error?.error??"internal_error",message:error?.message??"No fue posible completar la solicitud."});
  }
  return payload as T;
}
function json(method:string,value?:unknown):RequestInit{
  return {method,headers:{"content-type":"application/json"},...(value===undefined?{}:{body:JSON.stringify(value)})};
}
export function getApiHealth():Promise<ApiHealthResponse>{return request("/api/health");}
export function getCurrentSession():Promise<SessionResponse>{return request("/api/auth/session");}
export function login(username:string,password:string):Promise<{authenticated:true}>{return request("/api/auth/login",json("POST",{username,password}));}
export function register(fullName:string,username:string,email:string,password:string):Promise<unknown>{return request("/api/auth/register",json("POST",{fullName,username,email,password}));}
export function recover(identifier:string):Promise<{message:string}>{return request("/api/auth/recovery",json("POST",{identifier}));}
export function logout():Promise<{ok:true}>{return request("/api/auth/logout",json("POST"));}
export function getCatalog():Promise<CatalogResponse>{return request("/api/catalog");}
export function callRpc<T=unknown>(name:string,args:Record<string,unknown>={}):Promise<T>{return request("/api/rpc",json("POST",{name,args} satisfies RpcRequest));}
export async function uploadProfilePhoto(file:File):Promise<unknown>{
  const response=await fetch("/api/profile/photo",{method:"POST",body:file,headers:{"content-type":file.type},credentials:"same-origin",cache:"no-store"});
  const data=await response.json().catch(()=>null);
  if(!response.ok)throw new ApiError(response.status,{error:"internal_error",message:(data as any)?.error??"No se pudo actualizar la fotografía."});
  return data;
}
export function deleteProfilePhoto():Promise<unknown>{return request("/api/profile/photo",json("DELETE"));}
