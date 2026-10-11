export type Row=Record<string,any>
export interface Page<T=Row>{items:T[];page:number;pageSize:number;total:number}
export class ApiError extends Error {
  constructor(public status:number,public code:string,message:string,public fieldErrors:{field:string;message:string}[]=[],public requestId='',public retryAfter=0){super(message)}
}
let csrfToken=''
export async function csrf(){
  const r=await fetch('/api/auth/csrf',{credentials:'same-origin'})
  const payload=await r.json().catch(()=>({message:'无法建立安全会话，请确认后端已启动'}))
  if(!r.ok)throw new ApiError(r.status,payload.code||'HTTP_ERROR',payload.message||'无法建立安全会话，请稍后重试',[],payload.requestId||'',Number(r.headers.get('Retry-After'))||0)
  csrfToken=payload.data.token
}
export async function api<T=Row>(path:string,method='GET',body?:unknown):Promise<T>{
  if(method!=='GET'&&!csrfToken)await csrf()
  let response:Response
  try{response=await fetch('/api'+path,{method,credentials:'same-origin',headers:{...(body!==undefined?{'Content-Type':'application/json'}:{}),...(method!=='GET'?{'X-CSRF-TOKEN':csrfToken}:{})},body:body===undefined?undefined:JSON.stringify(body)})}
  catch{throw new Error('连接失败，输入已保留。请检查服务后重试。')}
  const payload=await response.json().catch(()=>({message:'服务返回异常，请确认后端已启动后重试'}))
  if(!response.ok){
    if(response.status===401&&!path.startsWith('/auth/')){csrfToken='';window.dispatchEvent(new Event('session-expired'))}
    if(response.status===403&&payload.code==='FORBIDDEN'){
      csrfToken=''
      // An expired session can be rejected by CSRF before authentication runs.
      // Check identity without retrying the original write or discarding form input.
      if(!path.startsWith('/auth/')){
        const identity=await fetch('/api/auth/me',{credentials:'same-origin'}).catch(()=>null)
        if(identity?.status===401){window.dispatchEvent(new Event('session-expired'));throw new ApiError(401,'UNAUTHENTICATED','会话已失效，请重新登录后再提交')}
      }
    }
    throw new ApiError(response.status,payload.code||'HTTP_ERROR',payload.message||'请求失败',payload.fieldErrors||[],payload.requestId||'',Number(response.headers.get('Retry-After'))||0)
  }
  if(['/auth/login','/auth/logout','/auth/password'].includes(path))csrfToken=''
  return payload.data as T
}
export function query(params:Record<string,unknown>){const q=new URLSearchParams();for(const [k,v]of Object.entries(params))if(v!==undefined&&v!==null&&v!=='')q.set(k,String(v));return '?'+q.toString()}
export async function all(path:string):Promise<Row[]>{let page=1;const rows:Row[]=[];while(true){const r=await api<Page>(path+query({page,pageSize:100}));rows.push(...r.items);if(rows.length>=r.total||!r.items.length)return rows;page++}}
export function message(error:unknown){return error instanceof Error?error.message:'操作失败，请稍后重试'}
export function dateTime(value:unknown){return value?new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',dateStyle:'short',timeStyle:'short',hour12:false}).format(new Date(String(value))):'—'}
export const labels:Record<string,string>={COURSE:'课程请假',CAMPUS:'离校 / 跨课程请假',PERSONAL:'事假',SICK:'病假',OTHER:'其他',PENDING:'待审批',APPROVED:'已批准',REJECTED:'已驳回',WITHDRAWN:'已撤回',SUBMITTED:'已提交',ADMIN:'管理员',TEACHER:'教师',STUDENT:'学生',PLANNED:'计划中',ACTIVE:'进行中',ARCHIVED:'已归档',DRAFT:'草稿',PUBLISHED:'已发布',CLOSED:'已关闭',CANCELLED:'已取消',ENROLLED:'修读中',DROPPED:'已退课',REQUIRED:'必修',ELECTIVE:'选修'}
export function display(value:any){if(value===true)return '启用';if(value===false)return '停用';if(value===null||value===undefined||value==='')return '—';return labels[value]||String(value)}
