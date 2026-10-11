<script setup lang="ts">
import {computed,ref,watch,onMounted} from 'vue'
import {api,all,query,dateTime} from '../api'
import type {Page,Row} from '../api'
import {state} from '../state'
import {useLoad} from '../useLoad'
import PageHeader from '../components/PageHeader.vue'
import ErrorNotice from '../components/ErrorNotice.vue'

const page=ref(1),offeringId=ref(''),offerings=ref<Row[]>([]),lookupError=ref<unknown>(null)
const options=computed(()=>offerings.value.filter(o=>!state.termId||o.termId===state.termId))
const {data,loading,error,load}=useLoad<Page>({items:[],page:1,pageSize:20,total:0},()=>api('/teacher/enrollments'+query({termId:state.termId||undefined,offeringId:offeringId.value,page:page.value})))
watch(()=>state.termId,()=>{offeringId.value='';page.value=1;void load()},{immediate:true})
async function lookups(){lookupError.value=null;try{offerings.value=await all('/teacher/offerings')}catch(e){lookupError.value=e}}
function filter(){page.value=1;void load()}
onMounted(lookups)
</script>

<template>
  <PageHeader title="授课人次明细" description="查看所选学期本人授课班的有效修读名单，退课及取消记录不计入。"><router-link to="/teacher/offerings"><el-button>我的授课 →</el-button></router-link></PageHeader>
  <ErrorNotice :error="error" retry @retry="load"/>
  <ErrorNotice :error="lookupError" retry @retry="lookups"/>
  <section class="panel" v-loading="loading">
    <div class="toolbar"><el-select v-model="offeringId" clearable filterable placeholder="全部授课班" aria-label="筛选授课班" @change="filter"><el-option v-for="o in options" :key="o.id" :value="o.id" :label="o.courseName+' · '+o.code"/></el-select></div>
    <p class="field-hint">{{offeringId?'当前授课班':'所选学期'}}共 {{data.total}} 人次。同一学生修读多个授课班时分别计数。</p>
    <el-table :data="data.items" empty-text="暂无有效修读学生">
      <el-table-column prop="studentName" label="学生" min-width="100"/>
      <el-table-column prop="studentNo" label="学号" min-width="140"/>
      <el-table-column prop="className" label="行政班" min-width="140"/>
      <el-table-column prop="courseName" label="课程" min-width="160"/>
      <el-table-column prop="offeringCode" label="开课编号" min-width="170"/>
      <el-table-column prop="termName" label="学期" min-width="150"/>
      <el-table-column label="选课时间" min-width="170"><template #default="{row}">{{dateTime(row.enrolledAt)}}</template></el-table-column>
      <el-table-column label="课程详情" width="150" fixed="right"><template #default="{row}"><router-link :to="'/teacher/offerings/'+row.offeringId"><el-button link type="primary">查看名单与成绩 ↗</el-button></router-link></template></el-table-column>
    </el-table>
    <el-pagination v-model:current-page="page" :total="data.total" :page-size="20" layout="total,prev,pager,next" @current-change="load"/>
  </section>
</template>
