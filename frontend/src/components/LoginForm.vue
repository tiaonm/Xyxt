<script setup lang="ts">
import {ref,onBeforeUnmount} from 'vue'
import {login} from '../state'
import {ApiError} from '../api'
import ErrorNotice from './ErrorNotice.vue'
const props=defineProps<{username?:string}>();const emit=defineEmits(['success'])
const username=ref(props.username||''),password=ref(''),busy=ref(false),error=ref<unknown>(null),capsLock=ref(false),remaining=ref(0)
let timer:ReturnType<typeof setInterval>|undefined
function countdown(seconds:number){if(timer)clearInterval(timer);const deadline=Date.now()+seconds*1000;const tick=()=>{remaining.value=Math.max(0,Math.ceil((deadline-Date.now())/1000));if(!remaining.value)clearInterval(timer)};tick();timer=setInterval(tick,500)}
onBeforeUnmount(()=>clearInterval(timer))
async function submit(){
  if(busy.value||remaining.value)return
  if(!username.value.trim()||!password.value){error.value=new Error('请填写账号和密码');return}
  busy.value=true;error.value=null
  try{await login(username.value.trim(),password.value);password.value='';emit('success')}
  catch(e){
    error.value=e
    if(e instanceof ApiError&&e.status===503)countdown((e.retryAfter||3)+Math.floor(Math.random()*3))
    else {password.value='';if(e instanceof ApiError&&e.status===429)countdown(e.retryAfter||60)}
  }
  finally{busy.value=false}
}
</script>
<template>
  <form @submit.prevent="submit" class="login-form">
    <ErrorNotice :error="error"/>
    <label for="login-username">账号</label>
    <el-input id="login-username" v-model="username" :disabled="!!props.username" autocomplete="username" size="large" placeholder="请输入教务账号" maxlength="64"/>
    <label for="login-password">密码</label>
    <el-input id="login-password" v-model="password" type="password" show-password autocomplete="current-password" size="large" placeholder="请输入密码" maxlength="72" @keyup="capsLock=$event.getModifierState('CapsLock')" @blur="capsLock=false"/>
    <p v-if="capsLock" class="field-hint" role="status">大写锁定已开启，请留意密码大小写。</p>
    <el-button native-type="submit" type="primary" size="large" :loading="busy" :disabled="remaining>0" class="full-width">{{remaining?`请 ${remaining} 秒后重试`:'安全登录'}} <span v-if="!remaining" aria-hidden="true">→</span></el-button>
    <p class="field-hint login-security-note">15 分钟内连续输错 5 次将锁定账号 15 分钟。首次登录须设置强密码后才能访问教务功能。</p>
  </form>
</template>
<style scoped>.login-security-note{margin:0;line-height:1.7}</style>
