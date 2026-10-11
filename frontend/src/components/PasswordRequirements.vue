<script setup lang="ts">
import {computed} from 'vue'
import {passwordRules} from '../passwordPolicy'
const props=defineProps<{password:string;username?:string}>()
const rules=computed(()=>passwordRules(props.password,props.username))
</script>
<template>
  <div class="password-requirements" aria-label="新密码要求">
    <b>新密码须满足全部要求</b>
    <ul><li v-for="rule in rules" :key="rule.label" :class="{met:rule.met}"><span aria-hidden="true">{{rule.met?'✓':'○'}}</span><span class="sr-only">{{rule.met?'已满足：':'未满足：'}}</span>{{rule.label}}</li></ul>
  </div>
</template>
<style scoped>
.password-requirements{padding:12px 16px;border-radius:8px;background:#f1f5fb;color:#526176;font-size:13px;line-height:1.8}
ul{list-style:none;padding:0;margin:5px 0 0}li{display:flex;gap:8px}.met{color:#167445}.sr-only{position:absolute;width:1px;height:1px;padding:0;margin:-1px;overflow:hidden;clip:rect(0,0,0,0);white-space:nowrap;border:0}
</style>
