<script setup lang="ts">
import {ref,computed,watch} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {api,all,query,dateTime,message} from '../api'
import type {Page} from '../api'
import {useLoad} from '../useLoad'
import {state} from '../state'
import {ElMessage} from 'element-plus'
import PageHeader from '../components/PageHeader.vue'
import ErrorNotice from '../components/ErrorNotice.vue'
const route=useRoute(),router=useRouter(),page=ref(1),busy=ref(false)
const filter=computed(()=>route.query.filter==='unread'?'unread':'all')
const {data,loading,error,load}=useLoad<Page>({items:[],page:1,pageSize:20,total:0},async()=>{
  if(filter.value==='all')return api<Page>('/notifications'+query({page:page.value,pageSize:20}))
  // Fetch all authorized pages before filtering so older unread items are not missed.
  const unread=(await all('/notifications')).filter(notice=>!notice.readAt)
  const currentPage=Math.min(page.value,Math.max(1,Math.ceil(unread.length/20)))
  page.value=currentPage
  return {items:unread.slice((currentPage-1)*20,currentPage*20),page:currentPage,pageSize:20,total:unread.length}
})
watch(filter,()=>{page.value=1;void load()},{immediate:true})
function selectFilter(value:string|number){void router.push({path:'/notifications',query:value==='unread'?{filter:'unread'}:{}})}
async function read(id?:string){busy.value=true;try{await api(id?`/notifications/${id}/read`:'/notifications/read-all','POST');await load();state.unread=(await api('/notifications/unread-count')).count}catch(e){ElMessage.error(message(e))}finally{busy.value=false}}
</script>
<template>
  <PageHeader title="通知中心" description="选课、教学、成绩和请假审批动态，及时掌握。"><el-button :loading="busy" :disabled="!state.unread" @click="read()">全部标为已读</el-button></PageHeader>
  <ErrorNotice :error="error" retry @retry="load"/>
  <section class="panel" v-loading="loading">
    <el-tabs :model-value="filter" aria-label="通知筛选" @update:model-value="selectFilter"><el-tab-pane label="全部通知" name="all"/><el-tab-pane label="仅未读" name="unread"/></el-tabs>
    <p class="field-hint">{{filter==='unread'?'未读通知':'全部通知'}} · 共 {{data.total}} 条</p>
    <el-empty v-if="!data.items.length&&!error&&!loading" :description="filter==='unread'?'暂无未读通知，已读消息可切换到全部通知查看':'暂无通知，教学动态会显示在这里'"/>
    <article v-for="notice in data.items" :key="notice.id" class="notification-row"><span class="notice-dot" :class="{read:notice.readAt}"></span><div><h3>{{notice.title}}</h3><p>{{notice.body}}</p><small>{{dateTime(notice.createdAt)}}</small><p v-if="notice.entityType==='LEAVE'"><router-link :to="`/${state.user!.role.toLowerCase()}/leaves?id=${notice.entityId}`">查看请假申请 →</router-link></p></div><el-button v-if="!notice.readAt" link type="primary" :disabled="busy" @click="read(notice.id)">标为已读</el-button><span v-else class="muted">已读</span></article>
    <el-pagination v-if="data.total>20" v-model:current-page="page" :total="data.total" :page-size="20" layout="total, prev, pager, next" @current-change="load"/>
  </section>
</template>
