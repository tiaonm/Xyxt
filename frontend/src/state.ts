import {reactive} from 'vue'
import {api,all} from './api'
import type {Row} from './api'
export interface User {id:string;username:string;role:'ADMIN'|'TEACHER'|'STUDENT';mustChangePassword:boolean}
export const state=reactive({user:null as User|null,profile:{} as Row,terms:[] as Row[],termId:'',ready:false,expired:false,unread:0})
window.addEventListener('session-expired',()=>{if(state.user)state.expired=true})
export async function refreshContext(){
  if(!state.user||state.user.mustChangePassword)return
  const [profile,terms,notice]=await Promise.all([api('/me/profile'),all(state.user.role==='ADMIN'?'/admin/terms':'/me/terms'),api('/notifications/unread-count')])
  state.profile=profile;state.terms=terms
  if(!terms.some(t=>t.id===state.termId))state.termId=terms.find(t=>t.status==='ACTIVE')?.id||terms[0]?.id||''
  state.unread=notice.count
}
export async function initialize(){if(state.ready)return;try{state.user=await api<User>('/auth/me')}catch{}state.ready=true}
export async function login(username:string,password:string){state.user=await api<User>('/auth/login','POST',{username,password});state.expired=false;state.ready=true;return state.user}
export async function logout(){await api('/auth/logout','POST');state.user=null;state.profile={};state.terms=[];state.termId='';state.unread=0;state.expired=false}
