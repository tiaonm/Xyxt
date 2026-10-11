import {ref,shallowRef} from 'vue'
export function useLoad<T>(initial:T,task:()=>Promise<T>){
  const data=shallowRef<T>(initial),loading=ref(false),error=shallowRef<unknown>(null);let sequence=0
  async function load(){const ticket=++sequence;loading.value=true;error.value=null;try{const result=await task();if(ticket===sequence)data.value=result}catch(e){if(ticket===sequence){data.value=initial;error.value=e}}finally{if(ticket===sequence)loading.value=false}}
  return {data,loading,error,load}
}
