<script setup lang="ts">
import {onMounted,computed,watch} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {api,all,display} from '../api'
import type {Row} from '../api'
import {state} from '../state'
import {useLoad} from '../useLoad'
import PageHeader from '../components/PageHeader.vue'
import ErrorNotice from '../components/ErrorNotice.vue'

const route=useRoute(),router=useRouter()
const {data,loading,error,load}=useLoad<Row>({},()=>api('/student/insights'))
onMounted(load)
const detail=computed(()=>['earned','in-progress','elective'].includes(String(route.query.detail))?String(route.query.detail):'elective')
const percent=computed(()=>!data.value.targetConfigured?0:data.value.electiveTarget===0?100:Math.min(100,100*data.value.earnedElectiveCredits/data.value.electiveTarget))
const electives=computed(()=>(data.value.earnedCourses||[]).filter((course:Row)=>course.categorySnapshot==='ELECTIVE'))
const {data:pending,loading:pendingLoading,error:pendingError,load:loadPending}=useLoad<Row[]>([],async()=>{
  // Match the server's in-progress definition across all terms. Offering codes are unique.
  // These endpoints expose only this student's enrollments and published grades.
  const [enrollments,grades]=await Promise.all([all('/student/enrollments'),all('/student/grades')])
  const published=new Set(grades.map(grade=>grade.offeringCode))
  return enrollments.filter(enrollment=>enrollment.status==='ENROLLED'&&!published.has(enrollment.offeringCode))
})
watch(detail,value=>{if(value==='in-progress')void loadPending()},{immediate:true})
const pendingCredits=computed(()=>pending.value.reduce((sum,course)=>sum+Math.round(Number(course.creditSnapshot)*100),0)/100)
function selectDetail(value:string|number){void router.push({path:'/student/insights',query:{detail:String(value)}})}
function termName(id:string){return state.terms.find(term=>term.id===id)?.name||'学期 '+id}
</script>

<template>
  <PageHeader title="学业进度" description="统计全部学期的修读记录，与工作台学分卡片保持相同范围。">
    <router-link to="/student/recommendations"><el-button type="primary">探索推荐课程 ↗</el-button></router-link>
  </PageHeader>
  <ErrorNotice :error="error" retry @retry="load"/>
  <div v-loading="loading">
    <div class="metric-grid">
      <router-link to="/student/insights?detail=earned" class="metric-card metric-link" aria-label="查看已获总学分明细"><div class="metric-top">已获总学分</div><strong>{{data.earnedCredits??'—'}}</strong><small>已发布且及格，按课程去重</small></router-link>
      <router-link to="/student/insights?detail=elective" class="metric-card metric-link" aria-label="查看选修学分计划"><div class="metric-top">已获选修学分</div><strong>{{data.earnedElectiveCredits??'—'}}</strong><small>按首次通过记录的性质统计</small></router-link>
      <router-link to="/student/insights?detail=in-progress" class="metric-card metric-link" aria-label="查看在修课程明细"><div class="metric-top">正在修读</div><strong>{{data.inProgressCredits??'—'}}</strong><small>{{data.inProgressCourseCount??'—'}} 门尚未发布成绩</small></router-link>
      <router-link to="/student/insights?detail=earned" class="metric-card metric-link" aria-label="查看已通过课程"><div class="metric-top">已通过课程</div><strong>{{data.earnedCourseCount??'—'}}</strong><small>重修同课程不重复计数</small></router-link>
    </div>
    <section class="panel">
      <el-tabs :model-value="detail" aria-label="学分明细分类" @update:model-value="selectDetail">
        <el-tab-pane label="已获学分明细" name="earned">
          <h2>已获学分明细</h2>
          <p class="muted">共 {{data.earnedCourseCount??'—'}} 门课程，计入 {{data.earnedCredits??'—'}} 学分。{{data.creditRule}}</p>
          <el-table :data="data.earnedCourses||[]" empty-text="暂无已发布且及格的课程学分">
            <el-table-column prop="courseName" label="课程" min-width="160"/>
            <el-table-column prop="termName" label="首次通过学期" min-width="160"/>
            <el-table-column label="课程性质" min-width="100"><template #default="{row}">{{display(row.categorySnapshot)}}</template></el-table-column>
            <el-table-column prop="creditSnapshot" label="计入学分" width="100"/>
            <el-table-column prop="score" label="成绩" width="90"/>
          </el-table>
        </el-tab-pane>
        <el-tab-pane label="在修课程明细" name="in-progress">
          <h2>在修课程明细</h2>
          <p class="muted">全部学期中，仍在有效修读且尚未发布成绩的课程。已退课、已取消及已有发布成绩的记录不计入。</p>
          <ErrorNotice :error="pendingError" retry @retry="loadPending"/>
          <p v-if="!pendingLoading&&!pendingError" class="field-hint">当前明细共 {{pending.length}} 门，合计 {{pendingCredits}} 学分。</p>
          <el-table :data="pending" v-loading="pendingLoading" empty-text="暂无正在修读且未发布成绩的课程">
            <el-table-column prop="courseName" label="课程" min-width="160"/>
            <el-table-column prop="offeringCode" label="开课编号" min-width="140"/>
            <el-table-column label="学期" min-width="160"><template #default="{row}">{{termName(row.termId)}}</template></el-table-column>
            <el-table-column prop="teacherName" label="教师" min-width="100"/>
            <el-table-column prop="creditSnapshot" label="在修学分" width="100"/>
          </el-table>
          <div class="inline-note"><router-link to="/student/records/enrollments">查看所选学期的全部修读与退课记录 →</router-link></div>
        </el-tab-pane>
        <el-tab-pane label="选修学分计划" name="elective">
          <h2>选修学分计划</h2>
          <p class="muted">按你的专业与入学年份核对培养计划，已获选修学分统计全部学期。</p>
          <template v-if="data.targetConfigured">
            <div class="large-number">{{data.earnedElectiveCredits}} <small>/ {{data.electiveTarget}} 学分</small></div>
            <div class="progress-track" role="progressbar" :aria-valuenow="percent" aria-valuemin="0" aria-valuemax="100" aria-label="选修学分进度"><div :style="{width:percent+'%'}"></div></div>
            <p class="muted">{{data.remainingElectiveCredits>0?'还需完成 '+data.remainingElectiveCredits+' 选修学分，选课时请同时参考时间安排与先修要求。':'已达到当前选修学分目标，请继续关注培养方案中的其他要求。'}}</p>
            <el-table :data="electives" empty-text="暂无已计入计划的选修学分">
              <el-table-column prop="courseName" label="已计入的选修课程" min-width="160"/>
              <el-table-column prop="termName" label="首次通过学期" min-width="160"/>
              <el-table-column prop="creditSnapshot" label="计入学分" width="100"/>
            </el-table>
          </template>
          <el-empty v-else-if="!loading&&!error" description="尚未配置学分目标，请联系教务老师" :image-size="80"/>
          <p class="field-hint">{{data.planMessage}}</p>
        </el-tab-pane>
      </el-tabs>
    </section>
    <section class="panel"><div class="panel-heading"><h2>成绩提醒</h2><span class="muted">仅来自本人已发布成绩</span></div><el-table :data="data.failedAttempts||[]" empty-text="暂无已发布的不及格记录"><el-table-column prop="courseName" label="课程" min-width="150"/><el-table-column prop="termName" label="学期" min-width="150"/><el-table-column prop="score" label="成绩" width="85"/><el-table-column prop="passScore" label="及格线" width="85"/><el-table-column label="修读情况" min-width="180"><template #default="{row}"><span :class="row.coursePassed?'muted':'warning-text'">{{row.coursePassed?'该课程已有及格记录':'尚未取得该课程学分'}}</span></template></el-table-column></el-table></section>
  </div>
</template>
