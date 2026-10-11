<script setup lang="ts">
import {computed,watch} from 'vue'
import type {Component} from 'vue'
import {RouterLink,useRouter} from 'vue-router'
import {ArrowRight,Bell,Calendar,DataAnalysis,Grid,Medal,School,Setting,TrendCharts,User} from '@element-plus/icons-vue'
import {state} from '../state'
import {api,query,dateTime,display} from '../api'
import type {Row,Page} from '../api'
import {useLoad} from '../useLoad'
import PageHeader from '../components/PageHeader.vue'
import ErrorNotice from '../components/ErrorNotice.vue'
import StatusTag from '../components/StatusTag.vue'
import {termWorkspaces,termMilestones} from '../termWorkspace'

const router=useRouter(),role=computed(()=>state.user!.role)
const term=computed(()=>state.terms.find(t=>t.id===state.termId))
const workspace=computed(()=>termWorkspaces[role.value])
const today=new Intl.DateTimeFormat('zh-CN',{timeZone:'Asia/Shanghai',month:'long',day:'numeric',weekday:'long'}).format(new Date())
const {data,loading,error,load}=useLoad<Row>({},async()=>{
  const suffix=query({termId:state.termId||undefined})
  const [main,notices,teaching]=await Promise.all([
    role.value==='ADMIN'?api('/admin/dashboard'+suffix):role.value==='STUDENT'?api('/student/insights'):api('/teacher/dashboard'+suffix),
    api<Page>('/notifications?pageSize=4'),
    role.value==='TEACHER'?api<Page>('/teacher/offerings'+query({termId:state.termId||undefined,pageSize:5})):Promise.resolve(null)
  ])
  return {main,notices:notices.items,teaching:teaching?.items||[]}
})
watch(()=>state.termId,load,{immediate:true})
interface Metric {value:unknown;label:string;note:string;icon:Component;to?:string}
const metrics=computed<Metric[]>(()=>{
  const d=data.value.main||{}
  return role.value==='ADMIN'?
    [{value:d.studentCount,label:'在校学生',note:'已启用学生档案',icon:User,to:'/admin/catalog/students?enabled=true'},{value:d.teacherCount,label:'授课教师',note:'已启用教师档案',icon:School,to:'/admin/catalog/teachers?enabled=true'},{value:d.classCount,label:'行政班',note:'已启用行政班',icon:Grid,to:'/admin/catalog/classes?enabled=true'},{value:d.enrollmentCount,label:'有效修读',note:'所选学期修读人次',icon:TrendCharts,to:'/admin/records/enrollments'}]:
    role.value==='STUDENT'?
    [{value:d.earnedCredits,label:'已获学分',note:'已发布及格成绩，重修去重',icon:Medal,to:'/student/insights?detail=earned'},{value:d.inProgressCredits,label:'在修学分',note:'正在修读，尚未发布成绩',icon:Grid,to:'/student/insights?detail=in-progress'},{value:d.targetConfigured?d.remainingElectiveCredits:'—',label:'待修选修学分',note:d.targetConfigured?'依据专业培养计划':'尚未配置培养目标',icon:TrendCharts,to:'/student/insights?detail=elective'},{value:d.unreadCount,label:'未读通知',note:'课程与成绩动态',icon:Bell,to:'/notifications?filter=unread'}]:
    [{value:d.offeringCount,label:'授课班次',note:'所选学期全部授课班',icon:School,to:'/teacher/offerings'},{value:d.enrollmentCount,label:'授课人次',note:'所选学期有效修读人次',icon:User,to:'/teacher/enrollments'},{value:d.publishedCount,label:'已发布课程',note:'所选学期已发布的开课班',icon:Grid,to:'/teacher/offerings?status=PUBLISHED'},{value:d.unreadCount,label:'未读通知',note:'教学变更与提醒',icon:Bell,to:'/notifications?filter=unread'}]
})
const quick=computed(()=>role.value==='ADMIN'?
  [{title:'教学安排',note:'开课、排课与发布',path:'/admin/offerings',icon:Calendar},{title:'学生档案',note:'学生与班级信息',path:'/admin/catalog/students',icon:User},{title:'成绩查询',note:'成绩与发布情况',path:'/admin/records/grades',icon:DataAnalysis},{title:'学期计划',note:'学期窗口与节次',path:'/admin/catalog/terms',icon:Setting}]:
  role.value==='TEACHER'?
  [{title:'我的授课',note:'名单与成绩录入',path:'/teacher/offerings',icon:School},{title:'教学课表',note:'每周授课安排',path:'/timetable',icon:Calendar},{title:'通知中心',note:'教学变更与提醒',path:'/notifications',icon:Bell},{title:'个人中心',note:'教师资料与账号',path:'/profile',icon:User}]:
  [{title:'选课中心',note:'课程名额与选课条件',path:'/student/courses',icon:Grid},{title:'我的课表',note:'教学周与上课安排',path:'/timetable',icon:Calendar},{title:'成绩查询',note:'查看本人已发布成绩',path:'/student/records/grades',icon:DataAnalysis},{title:'课程推荐',note:'兴趣匹配与推荐依据',path:'/student/recommendations',icon:TrendCharts}])
const milestones=computed(()=>termMilestones(role.value,term.value))
const semester=computed(()=>{
  const d=data.value.main||{},t=term.value
  if(role.value==='TEACHER')return {value:t?d.offeringCount:'—',unit:'个授课班',icon:School,notes:[`有效修读 ${d.enrollmentCount??'—'} 人次`,`录分开始 ${dateTime(t?.gradingStart)}`]}
  if(role.value==='ADMIN')return {value:t?d.offeringCount:'—',unit:'个有效开课班',icon:Setting,notes:[`待发布成绩 ${d.unpublishedGradeCount??'—'} 条`,`有效修读 ${d.enrollmentCount??'—'} 人次`]}
  return {value:t?.weekCount,unit:'教学周',icon:Calendar,notes:[`选课截止 ${dateTime(t?.selectionEnd)}`,`选课上限 ${t?.creditLimit??'—'} 学分`]}
})
</script>

<template>
  <PageHeader :title="role==='STUDENT'?'学生工作台':role==='TEACHER'?'教师工作台':'教务工作台'" :description="role==='STUDENT'?'查看修读进度，办理选课，掌握课程与成绩动态。':role==='TEACHER'?'集中查看授课安排、学生名单与成绩工作。':'查看教学运行概况，管理学生档案与学期事务。'"><div class="today-label"><el-icon><Calendar/></el-icon>{{today}}</div></PageHeader>
  <ErrorNotice :error="error" retry @retry="load"/>
  <div v-loading="loading">
    <section class="welcome-panel">
      <div class="welcome-copy"><span class="welcome-label">{{display(role)}}工作空间</span><h2>{{state.profile.name||state.user?.username}}，欢迎回来</h2><p>{{role==='STUDENT'?'按计划完成修读，及时关注选课时间与成绩反馈。':role==='TEACHER'?'查看本学期教学任务，及时完成成绩录入与发布。':'从开课到成绩归档，集中处理本学期教务事务。'}}</p><el-button type="primary" @click="router.push(quick[0]!.path)">{{quick[0]!.title}}<el-icon><ArrowRight/></el-icon></el-button></div>
      <component :is="term?RouterLink:'div'" :to="term?workspace.path:undefined" class="semester-card" :class="['semester-'+role.toLowerCase(),{'semester-link':!!term}]" :aria-label="term?workspace.action:undefined">
        <div class="semester-card-top"><span>{{workspace.label}}</span><span class="semester-status">{{term?display(term.status):'待设置'}}</span></div>
        <h3>{{workspace.title}}</h3><p class="semester-term-name">{{term?.name||'尚未配置学期'}}</p>
        <div class="semester-card-bottom"><span><strong>{{semester.value??'—'}}</strong> {{semester.unit}}</span><el-icon><component :is="semester.icon"/></el-icon></div>
        <div v-if="term" class="semester-facts"><small v-for="note in semester.notes" :key="note">{{note}}</small></div><small v-else>{{workspace.empty}}</small>
        <span v-if="term" class="metric-action">{{workspace.action}} <el-icon><ArrowRight/></el-icon></span>
      </component>
    </section>
    <div class="metric-grid"><component :is="metric.to?RouterLink:'article'" v-for="(metric,i) in metrics" :key="metric.label" :to="metric.to" class="metric-card" :class="['tone-'+i,{'metric-link':!!metric.to}]" :aria-label="metric.to?'查看'+metric.label+'明细':undefined"><div class="metric-top">{{metric.label}}<span class="metric-icon"><el-icon><component :is="metric.icon"/></el-icon></span></div><strong>{{metric.value??'—'}}</strong><small>{{metric.note}}</small><span v-if="metric.to" class="metric-action">查看明细 <el-icon><ArrowRight/></el-icon></span></component></div>
    <section class="panel service-panel">
      <div class="panel-heading"><h2>教务服务</h2><span class="muted">常用业务入口</span></div>
      <div class="service-grid"><button v-for="(item,i) in quick" :key="item.path" class="service-tile" :class="'tone-'+i" @click="router.push(item.path)"><span class="service-icon"><el-icon><component :is="item.icon"/></el-icon></span><b>{{item.title}}</b><small>{{item.note}}</small><el-icon class="service-arrow"><ArrowRight/></el-icon></button></div>
      <div v-if="role==='STUDENT'" class="inline-note">学分以已发布及格成绩为准。<router-link to="/student/insights">查看学业进度与计算依据 →</router-link></div>
      <div v-if="role==='ADMIN'&&data.main" class="inline-note">当前所选学期有 <b>{{data.main.unpublishedGradeCount}}</b> 条有效修读成绩待发布。</div>
    </section>
    <div class="dashboard-columns">
      <section class="panel"><div class="panel-heading"><h2>{{workspace.timelineTitle}}</h2><span class="muted">以学校教学计划为准</span></div><div v-if="term" class="term-milestones"><div v-for="(item,i) in milestones" :key="item.label" class="milestone"><span class="milestone-index">0{{i+1}}</span><div><b>{{item.label}}</b><time>{{item.dateOnly?(item.value||'—'):dateTime(item.value)}}</time></div></div></div><el-empty v-else description="尚未配置学期日程" :image-size="70"/><p class="field-hint">{{workspace.hint}}</p></section>
      <section class="panel"><div class="panel-heading"><h2>通知与动态</h2><router-link to="/notifications">查看全部 →</router-link></div><el-empty v-if="!data.notices?.length" description="暂无教学通知" :image-size="70"/><router-link v-for="notice in data.notices" :key="notice.id" class="notice-preview" to="/notifications"><span class="notice-dot" :class="{read:notice.readAt}"></span><div><b>{{notice.title}}</b><p>{{notice.body}}</p><small>{{dateTime(notice.createdAt)}}</small></div></router-link></section>
    </div>
    <section v-if="role==='TEACHER'&&data.teaching?.length" class="panel"><div class="panel-heading"><h2>本学期授课</h2><router-link to="/teacher/offerings">管理全部课程 →</router-link></div><el-table :data="data.teaching"><el-table-column prop="courseName" label="课程"/><el-table-column prop="code" label="开课编号"/><el-table-column prop="enrolledCount" label="修读人数"/><el-table-column label="状态"><template #default="{row}"><StatusTag :value="row.status"/></template></el-table-column></el-table></section>
  </div>
</template>
