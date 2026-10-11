<script setup lang="ts">
import {computed,ref,watch,onBeforeUnmount} from 'vue'
import {ApiError,message} from '../api'
const props=defineProps<{error:unknown;retry?:boolean}>();defineEmits(['retry'])
const fields=computed(()=>props.error instanceof ApiError?props.error.fieldErrors:[])
const remaining=ref(0)
let timer:ReturnType<typeof setInterval>|undefined
watch(()=>props.error,error=>{
  if(timer)clearInterval(timer)
  remaining.value=0
  if(error instanceof ApiError&&(error.status===503||error.status===429)){
    const deadline=Date.now()+((error.retryAfter||3)+Math.floor(Math.random()*3))*1000
    const tick=()=>{remaining.value=Math.max(0,Math.ceil((deadline-Date.now())/1000));if(!remaining.value)clearInterval(timer)}
    tick();timer=setInterval(tick,500)
  }
},{immediate:true})
onBeforeUnmount(()=>clearInterval(timer))
</script>
<template><div v-if="error" class="error-notice" role="alert"><strong>{{message(error)}}</strong><div v-for="f in fields" :key="f.field">{{f.field}}：{{f.message}}</div><small v-if="error instanceof ApiError && error.requestId">请求编号 {{error.requestId}}</small><el-button v-if="retry" size="small" :disabled="remaining>0" @click="$emit('retry')">{{remaining?`请 ${remaining} 秒后重试`:'重试'}}</el-button></div></template>
