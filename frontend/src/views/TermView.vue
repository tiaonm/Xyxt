<script setup lang="ts">
import {computed,watch} from 'vue'
import {state} from '../state'
import {api,query,dateTime} from '../api'
import type {Row} from '../api'
import {useLoad} from '../useLoad'
import {termWorkspaces,termMilestones} from '../termWorkspace'
import PageHeader from '../components/PageHeader.vue'
import StatusTag from '../components/StatusTag.vue'
import ErrorNotice from '../components/ErrorNotice.vue'

const role=computed(()=>state.user?.role||'STUDENT')
const workspace=computed(()=>termWorkspaces[role.value])
const term=computed(()=>state.terms.find(item=>item.id===state.termId))
const milestones=computed(()=>termMilestones(role.value,term.value))
const {data,loading,error,load}=useLoad<Row>({},()=>{
  if(!term.value||role.value==='STUDENT')return Promise.resolve({})
  return api('/'+role.value.toLowerCase()+'/dashboard'+query({termId:state.termId}))
})
watch([()=>state.termId,role],load,{immediate:true})
const workItems=computed(()=>role.value==='TEACHER'?[
  {label:'本人授课',value:data.value.offeringCount,unit:'个开课班',note:'查看全部授课与成绩入口',path:'/teacher/offerings'},
  {label:'授课名单',value:data.value.enrollmentCount,unit:'人次',note:'查看有效修读学生明细',path:'/teacher/enrollments'},
  {label:'已发布授课班',value:data.value.publishedCount,unit:'个开课班',note:'查看已发布的授课安排',path:'/teacher/offerings?status=PUBLISHED'}
]:[
  {label:'全校教学运行',value:data.value.offeringCount,unit:'个有效开课班',note:'查看全校开课与排课安排',path:'/admin/offerings'},
  {label:'全校修读情况',value:data.value.enrollmentCount,unit:'人次',note:'查看有效修读明细',path:'/admin/records/enrollments'},
  {label:'成绩发布工作',value:data.value.unpublishedGradeCount,unit:'条待发布',note:'查看成绩及发布情况',path:'/admin/records/grades'}
])
const links=computed(()=>role.value==='ADMIN'?
  [{label:'维护学期窗口与节次',path:'/admin/catalog/terms'},{label:'管理教学安排',path:'/admin/offerings'},{label:'查看操作审计',path:'/admin/records/audit'}]:
  role.value==='TEACHER'?
  [{label:'查看教学课表',path:'/timetable'},{label:'进入课程名单与录分',path:'/teacher/offerings'},{label:'处理请假审批',path:'/teacher/leaves'}]:
  [{label:'进入选课中心',path:'/student/courses'},{label:'查看本学期课表',path:'/timetable'},{label:'查看累计学业进度',path:'/student/insights'}])
const gradingNotice=computed(()=>{
  if(term.value?.status!=='ACTIVE')return '当前学期未处于进行中，不能录入或发布成绩。'
  if(!term.value?.gradingStart)return '尚未配置录分开始时间，请联系教务老师。'
  return Date.now()<new Date(term.value.gradingStart).getTime()?'尚未到录分时间，可先查看授课名单与教学安排。':'已到录分时间，请进入本人授课班完成成绩录入与发布。'
})
</script>

<template>
  <PageHeader :title="workspace.title" :description="workspace.description"><router-link to="/" class="back-link">返回工作台 →</router-link></PageHeader>
  <template v-if="term">
    <section class="panel">
      <div class="panel-heading"><h2>{{term.name}}</h2><StatusTag :value="term.status"/></div>
      <div class="term-detail-grid">
        <dl class="details-list"><dt>学期编号</dt><dd>{{term.code}}</dd><dt>开学日期</dt><dd>{{term.startDate}}</dd><dt>教学周数</dt><dd>{{term.weekCount}} 周</dd></dl>
        <dl v-if="role==='STUDENT'" class="details-list"><dt>选课学分上限</dt><dd>{{term.creditLimit}} 学分</dd><dt>课程及格标准</dt><dd>{{term.passScore}} 分</dd><dt>修读提醒</dt><dd>根据培养计划选择课程，留意选课与退课期限。</dd></dl>
        <dl v-else-if="role==='TEACHER'" class="details-list"><dt>录分开始</dt><dd>{{dateTime(term.gradingStart)}}</dd><dt>成绩及格线</dt><dd>{{term.passScore}} 分</dd><dt>教学提醒</dt><dd>{{gradingNotice}}</dd></dl>
        <dl v-else class="details-list"><dt>选课学分上限</dt><dd>{{term.creditLimit}} 学分</dd><dt>成绩及格线</dt><dd>{{term.passScore}} 分</dd><dt>配置管理</dt><dd><router-link to="/admin/catalog/terms">维护学期状态、窗口与节次 →</router-link></dd></dl>
      </div>
    </section>
    <template v-if="role!=='STUDENT'">
      <ErrorNotice :error="error" retry @retry="load"/>
      <section class="panel" v-loading="loading">
        <div class="panel-heading"><h2>{{role==='TEACHER'?'我的学期教学任务':'全校学期运行概况'}}</h2><span class="muted">当前所选学期</span></div>
        <div class="term-work-items">
          <router-link v-for="item in workItems" :key="item.label" class="term-work-item" :to="item.path"><b>{{item.label}}</b><div><strong>{{item.value??'—'}}</strong><span>{{item.unit}}</span></div><small>{{item.note}} →</small></router-link>
        </div>
        <p class="field-hint">{{role==='TEACHER'?'仅统计本人授课；同一学生修读多个授课班时分别计人次。':'有效开课班包括已发布与已关闭选课的班次；待发布成绩包含尚未录入和草稿成绩。'}}</p>
      </section>
    </template>
    <section class="panel">
      <div class="panel-heading"><h2>{{workspace.timelineTitle}}</h2><span class="muted">北京时间</span></div>
      <div class="term-milestones">
        <div v-for="(item,index) in milestones" :key="item.label" class="milestone"><span class="milestone-index">0{{index+1}}</span><div><b>{{item.label}}</b><time>{{item.dateOnly?(item.value||'—'):dateTime(item.value)}}</time></div></div>
      </div>
      <p class="field-hint">{{workspace.hint}}</p>
    </section>
    <section class="panel">
      <h2>{{role==='STUDENT'?'我的学习入口':role==='TEACHER'?'教学工作入口':'教务管理入口'}}</h2>
      <div class="term-related-links"><router-link v-for="link in links" :key="link.path" :to="link.path">{{link.label}} →</router-link></div>
    </section>
  </template>
  <section v-else class="panel"><el-empty :description="workspace.empty"/><router-link v-if="role==='ADMIN'" to="/admin/catalog/terms">配置学期计划 →</router-link></section>
</template>

<style scoped>
.term-detail-grid{display:grid;grid-template-columns:1fr 1fr;gap:24px}
.term-related-links{display:flex;flex-wrap:wrap;gap:16px 28px;margin-top:20px}
.term-related-links a,.back-link{font-size:14px;line-height:1.8}
.term-work-items{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px}
.term-work-item{display:block;border:1px solid #e3e9f3;border-radius:8px;padding:18px;color:#324769;transition:border-color .15s,background .15s}
.term-work-item:hover{border-color:#99b2f5;background:#f7f9ff}
.term-work-item b{font-size:13px;font-weight:500}
.term-work-item div{display:flex;align-items:baseline;flex-wrap:wrap;gap:8px;margin:12px 0}
.term-work-item strong{font-size:28px;font-weight:600}
.term-work-item span,.term-work-item small{font-size:12px}
.term-work-item small{color:#3265eb}
@media(max-width:640px){.term-detail-grid{grid-template-columns:1fr;gap:0}.term-work-items{grid-template-columns:1fr}}
</style>
