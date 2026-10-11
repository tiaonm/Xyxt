<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {api,query,display} from '../api'
import type {Page} from '../api'
import {state} from '../state'
import {useLoad} from '../useLoad'
import PageHeader from '../components/PageHeader.vue'
import ErrorNotice from '../components/ErrorNotice.vue'
import StatusTag from '../components/StatusTag.vue'

const route=useRoute(),router=useRouter(),page=ref(1)
const statuses=['DRAFT','PUBLISHED','CLOSED','CANCELLED']
const status=computed(()=>statuses.includes(String(route.query.status))?String(route.query.status):'')
const {data,loading,error,load}=useLoad<Page>({items:[],page:1,pageSize:20,total:0},()=>api('/teacher/offerings'+query({termId:state.termId||undefined,status:status.value,page:page.value})))
watch([()=>state.termId,status],()=>{page.value=1;void load()},{immediate:true})
function selectStatus(value:string){void router.push({path:'/teacher/offerings',query:value?{status:value}:{}})}
</script>

<template>
  <PageHeader title="我的授课" description="查看所授课程的学生名单，完成成绩录入、发布与教学分析。"><router-link to="/timetable"><el-button>教学课表 →</el-button></router-link></PageHeader>
  <ErrorNotice :error="error" retry @retry="load"/>
  <section class="panel" v-loading="loading">
    <div class="toolbar"><el-select :model-value="status" clearable placeholder="全部状态" aria-label="授课状态" @update:model-value="selectStatus"><el-option v-for="s in statuses" :key="s" :value="s" :label="display(s)"/></el-select><el-button v-if="status" text @click="selectStatus('')">查看全部授课</el-button></div>
    <p class="field-hint">{{status?display(status):'全部状态'}} · 共 {{data.total}} 个开课班，与工作台所选学期一致。</p>
    <el-table :data="data.items" empty-text="该学期暂无符合条件的授课安排">
      <el-table-column prop="courseName" label="课程" min-width="170"/>
      <el-table-column prop="code" label="开课编号" min-width="165"/>
      <el-table-column prop="creditSnapshot" label="学分" width="80"/>
      <el-table-column prop="enrolledCount" label="有效人数" width="100"/>
      <el-table-column label="状态" width="100"><template #default="{row}"><StatusTag :value="row.status"/></template></el-table-column>
      <el-table-column label="课程管理" width="170" fixed="right"><template #default="{row}"><router-link :to="'/teacher/offerings/'+row.id"><el-button link type="primary">名单 · 成绩 · 分析 ↗</el-button></router-link></template></el-table-column>
    </el-table>
    <el-pagination v-model:current-page="page" :total="data.total" :page-size="20" layout="total,prev,pager,next" @current-change="load"/>
  </section>
</template>
