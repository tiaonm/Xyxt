<script setup lang="ts">
import {computed,ref,watch} from 'vue'
import {useRoute} from 'vue-router'
import {ElMessage,ElMessageBox} from 'element-plus'
import {Plus} from '@element-plus/icons-vue'
import {api,query,dateTime,display} from '../api'
import type {Row,Page} from '../api'
import {state} from '../state'
import {useLoad} from '../useLoad'
import PageHeader from '../components/PageHeader.vue'
import ErrorNotice from '../components/ErrorNotice.vue'
import StatusTag from '../components/StatusTag.vue'

const route=useRoute(),role=state.user!.role,student=role==='STUDENT',admin=role==='ADMIN',base=`/${role.toLowerCase()}/leaves`
const title=student?'我的请假':admin?'请假管理':'请假审批'
const status=ref(role==='TEACHER'?'PENDING':''),kind=ref(''),page=ref(1)
const statuses=['PENDING','APPROVED','REJECTED','WITHDRAWN']
const {data,loading,error,load}=useLoad<Page>({items:[],page:1,pageSize:20,total:0},()=>api(base+query({page:page.value,status:status.value,kind:kind.value})))
watch([status,kind],()=>{page.value=1;void load()},{immediate:true})
const newOpen=ref(false),saving=ref(false),formError=ref<unknown>(null)
const form=ref<Row>({})
const {data:options,loading:optionsLoading,error:optionsError,load:loadOptions}=useLoad<Row>({courses:[]},()=>api(base+'/options'))
const selectedCourse=computed(()=>options.value.courses?.find((c:Row)=>c.id===form.value.offeringId))
function create(){form.value={kind:'COURSE',leaveType:'PERSONAL',offeringId:'',startsAt:'',endsAt:'',reason:'',destination:''};formError.value=null;newOpen.value=true;void loadOptions()}
async function submit(){
  if(saving.value)return
  formError.value=null
  if(!form.value.startsAt||!form.value.endsAt||!form.value.reason?.trim()||(form.value.kind==='COURSE'?!form.value.offeringId:!form.value.destination?.trim())){formError.value=new Error('请完整填写请假范围、起止时间和原因');return}
  if(new Date(form.value.endsAt)<=new Date(form.value.startsAt)){formError.value=new Error('结束时间须晚于开始时间');return}
  saving.value=true
  try{
    const f=form.value
    const result=await api(base,'POST',{kind:f.kind,leaveType:f.leaveType,startsAt:f.startsAt,endsAt:f.endsAt,reason:f.reason,...(f.kind==='COURSE'?{offeringId:f.offeringId}:{destination:f.destination})})
    newOpen.value=false;ElMessage.success('请假申请已提交，等待负责教师审批');page.value=1;status.value='';void load();void showDetail(result.id)
  }catch(e){formError.value=e}finally{saving.value=false}
}
const detailOpen=ref(false),detailId=ref(''),detail=ref<Row|null>(null),detailLoading=ref(false),detailError=ref<unknown>(null),actionError=ref<unknown>(null),acting=ref(false),note=ref('')
let detailSequence=0
async function showDetail(id:string,preserveNote=false){
  if(!/^[1-9]\d*$/.test(String(id)))return
  const sequence=++detailSequence
  detailId.value=String(id);detailOpen.value=true;detailLoading.value=true;detailError.value=null;actionError.value=null;detail.value=null;if(!preserveNote)note.value=''
  try{const result=await api(base+'/'+id);if(sequence===detailSequence)detail.value=result}catch(e){if(sequence===detailSequence)detailError.value=e}finally{if(sequence===detailSequence)detailLoading.value=false}
}
watch(()=>route.query.id,id=>{if(typeof id==='string')void showDetail(id)},{immediate:true})
const canWithdraw=computed(()=>student&&detail.value&&(detail.value.status==='PENDING'||(detail.value.status==='APPROVED'&&new Date(detail.value.startsAt)>new Date())))
async function afterAction(result:Row){detail.value=result;actionError.value=null;note.value='';void load();try{state.unread=(await api('/notifications/unread-count')).count}catch{/* Notifications can be refreshed independently from the completed decision. */}}
async function review(decision:string){
  if(!detail.value||acting.value)return
  actionError.value=null;if(!note.value.trim()){actionError.value=new Error('请填写审批意见，便于学生了解处理依据');return}
  acting.value=true
  try{await afterAction(await api(base+'/'+detail.value.id+'/review','POST',{version:detail.value.version,decision,note:note.value}));ElMessage.success(decision==='APPROVED'?'已批准请假':'已驳回请假')}catch(e){actionError.value=e}finally{acting.value=false}
}
async function withdraw(){
  if(!detail.value||acting.value)return
  try{await ElMessageBox.confirm('撤回后原申请不再有效，记录仍会保留。如需请假，请重新提交。','撤回请假',{confirmButtonText:'确认撤回',cancelButtonText:'保留申请',type:'warning'})}catch{return}
  acting.value=true;actionError.value=null
  try{await afterAction(await api(base+'/'+detail.value.id+'/withdraw','POST',{version:detail.value.version}));ElMessage.success('已撤回请假申请')}catch(e){actionError.value=e}finally{acting.value=false}
}
</script>

<template>
  <PageHeader :title="title" :description="student?'课程请假交由授课教师审批；离校或跨课程请假交由班级负责教师审批。':admin?'查看全校两类请假申请，必要时可代办审批，处理过程全程留痕。':'处理分配给你的课程请假及所负责班级的离校、跨课程请假。'">
    <el-button v-if="student" type="primary" :icon="Plus" @click="create">新建请假申请</el-button>
    <router-link v-if="admin" to="/admin/catalog/classes"><el-button>配置班级负责教师</el-button></router-link>
  </PageHeader>
  <div class="leave-guide"><div><b>课程请假</b><span>选择本人在修课程 → 授课教师审批</span></div><div><b>离校 / 跨课程请假</b><span>填写时间与去向 / 涉及范围 → 班级负责教师审批</span></div></div>
  <ErrorNotice :error="error" retry @retry="load"/>
  <section class="panel">
    <div class="toolbar">
      <el-select v-model="status" placeholder="全部状态" aria-label="请假状态"><el-option label="全部状态" value=""/><el-option v-for="s in statuses" :key="s" :value="s" :label="display(s)"/></el-select>
      <el-select v-model="kind" placeholder="全部方式" aria-label="请假方式"><el-option label="全部方式" value=""/><el-option label="课程请假" value="COURSE"/><el-option label="离校 / 跨课程请假" value="CAMPUS"/></el-select>
      <el-button @click="load">刷新</el-button><span class="muted">共 {{data.total}} 条申请</span>
    </div>
    <p class="field-hint">请假记录跨学期展示，不受顶部学期筛选影响。</p>
    <el-table :data="data.items" v-loading="loading" row-key="id" empty-text="暂无符合条件的请假申请">
      <el-table-column prop="id" label="申请编号" width="95"/>
      <el-table-column v-if="!student" label="申请人" min-width="145"><template #default="{row}"><b>{{row.studentName}}</b><div class="field-hint">{{row.studentNo}} · {{row.className}}</div></template></el-table-column>
      <el-table-column label="方式 / 范围" min-width="180"><template #default="{row}">{{display(row.kind)}}<div class="field-hint">{{row.courseName||row.className}}<template v-if="row.offeringCode"> · {{row.offeringCode}}</template></div></template></el-table-column>
      <el-table-column label="请假时间（北京）" min-width="185"><template #default="{row}">{{dateTime(row.startsAt)}}<div class="field-hint">至 {{dateTime(row.endsAt)}}</div></template></el-table-column>
      <el-table-column prop="reviewerName" label="负责教师" min-width="100"/>
      <el-table-column label="状态" min-width="100"><template #default="{row}"><StatusTag :value="row.status"/></template></el-table-column>
      <el-table-column label="操作" fixed="right" width="110"><template #default="{row}"><el-button link type="primary" @click="showDetail(row.id)">{{!student&&row.status==='PENDING'?'查看并审批':'查看详情'}}</el-button></template></el-table-column>
    </el-table>
    <el-pagination v-model:current-page="page" :total="data.total" :page-size="20" layout="total,prev,pager,next" @current-change="load"/>
  </section>
  <el-dialog v-model="newOpen" title="新建请假申请" width="720px" :close-on-click-modal="false" :close-on-press-escape="!saving" :show-close="!saving">
    <ErrorNotice :error="optionsError" retry @retry="loadOptions"/><ErrorNotice :error="formError"/>
    <el-form :model="form" label-position="top" :disabled="saving||optionsLoading" @submit.prevent="submit">
      <el-form-item label="请假方式" required><el-radio-group v-model="form.kind"><el-radio-button value="COURSE">课程请假</el-radio-button><el-radio-button value="CAMPUS">离校 / 跨课程请假</el-radio-button></el-radio-group></el-form-item>
      <el-form-item v-if="form.kind==='COURSE'" label="在修课程" required><el-select v-model="form.offeringId" filterable placeholder="选择需要请假的在修课程" aria-label="在修课程"><el-option v-for="c in options.courses" :key="c.id" :value="c.id" :label="`${c.courseName} · ${c.code} · ${c.termName}`"/></el-select><span v-if="selectedCourse" class="field-hint">审批教师：{{selectedCourse.reviewerName}}</span><span v-else-if="!optionsLoading&&!options.courses?.length" class="field-hint">暂无可申请的在修课程。需已选课，且学期进行中、成绩尚未发布。</span></el-form-item>
      <template v-else><el-alert :type="options.campusReviewer?'info':'warning'" :closable="false" :title="options.campusReviewer?`${options.className} · 审批教师：${options.campusReviewer.name}`:'班级未配置可用的负责教师，请联系管理员在行政班中设置。'" class="form-note"/><el-form-item label="去向 / 涉及范围" required><el-input v-model="form.destination" maxlength="200" show-word-limit placeholder="如：离校去向，或校内活动及涉及的课程范围"/></el-form-item></template>
      <el-form-item label="请假类别" required><el-radio-group v-model="form.leaveType"><el-radio value="PERSONAL">事假</el-radio><el-radio value="SICK">病假</el-radio><el-radio value="OTHER">其他</el-radio></el-radio-group></el-form-item>
      <div class="form-grid"><el-form-item label="开始时间（北京时间）" required><el-date-picker v-model="form.startsAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss+08:00" format="YYYY-MM-DD HH:mm" placeholder="选择开始时间" aria-label="请假开始时间"/></el-form-item><el-form-item label="结束时间（北京时间）" required><el-date-picker v-model="form.endsAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss+08:00" format="YYYY-MM-DD HH:mm" placeholder="选择结束时间" aria-label="请假结束时间"/></el-form-item></div>
      <p class="field-hint">开始时间须晚于当前时间，单次最长 30 天。课程请假须在对应学期教学日期内。</p>
      <el-form-item label="请假原因" required><el-input v-model="form.reason" type="textarea" :rows="4" maxlength="1000" show-word-limit placeholder="说明请假事由，仅本人、负责审批的教师和管理员可查看"/></el-form-item>
    </el-form>
    <template #footer><el-button :disabled="saving" @click="newOpen=false">取消</el-button><el-button type="primary" :loading="saving" :disabled="optionsLoading||!!optionsError||(form.kind==='CAMPUS'&&!options.campusReviewer)" @click="submit">提交申请</el-button></template>
  </el-dialog>
  <el-dialog v-model="detailOpen" title="请假申请详情" width="760px" :close-on-click-modal="false" :close-on-press-escape="!acting" :show-close="!acting">
    <ErrorNotice :error="detailError" retry @retry="showDetail(detailId,true)"/>
    <div v-loading="detailLoading" :class="{'loading-space':detailLoading}">
      <template v-if="detail">
        <div class="panel-heading"><b>申请 #{{detail.id}} · {{detail.studentName}}</b><StatusTag :value="detail.status"/></div>
        <dl class="details-list leave-details"><dt>方式 / 类别</dt><dd>{{display(detail.kind)}} · {{display(detail.leaveType)}}</dd><dt>学生与班级</dt><dd>{{detail.studentName}} · {{detail.studentNo}} · {{detail.className}}</dd><dt v-if="detail.courseName">课程</dt><dd v-if="detail.courseName">{{detail.courseName}} · {{detail.offeringCode}} · {{detail.termName}}</dd><dt>起止时间</dt><dd>{{dateTime(detail.startsAt)}} 至 {{dateTime(detail.endsAt)}}（北京）</dd><dt>负责教师</dt><dd>{{detail.reviewerName}}</dd><dt v-if="detail.destination">去向 / 范围</dt><dd v-if="detail.destination">{{detail.destination}}</dd><dt>请假原因</dt><dd>{{detail.reason}}</dd><dt>提交时间</dt><dd>{{dateTime(detail.createdAt)}}</dd><template v-if="detail.reviewedAt"><dt>审批人 / 时间</dt><dd>{{detail.reviewedByName}} · {{dateTime(detail.reviewedAt)}}</dd><dt>审批意见</dt><dd>{{detail.reviewNote}}</dd></template></dl>
        <h3>处理记录</h3>
        <el-timeline><el-timeline-item v-for="a in detail.actions" :key="a.id" :timestamp="dateTime(a.createdAt)"><b>{{display(a.action)}}</b> · {{display(a.actorRole)}} {{a.actorName}}<span v-if="a.actorRole==='ADMIN'">（管理员代办）</span><p v-if="a.note" class="leave-note">{{a.note}}</p></el-timeline-item></el-timeline>
        <ErrorNotice :error="actionError"/>
        <el-button v-if="actionError" text type="primary" :disabled="acting" @click="showDetail(detailId,true)">刷新申请状态（保留审批意见）</el-button>
        <el-form v-if="!student&&detail.status==='PENDING'" label-position="top" :disabled="acting" @submit.prevent><el-form-item :label="admin?'代办审批意见':'审批意见'" required><el-input v-model="note" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="请说明批准或驳回的依据"/></el-form-item><p v-if="admin" class="field-hint">代办后将通知学生和原负责教师，并保留你的操作记录。</p><el-button type="primary" :loading="acting" @click="review('APPROVED')">批准请假</el-button><el-button type="danger" plain :disabled="acting" @click="review('REJECTED')">驳回申请</el-button></el-form>
        <el-button v-if="canWithdraw" type="danger" plain :loading="acting" @click="withdraw">撤回申请</el-button>
      </template>
    </div>
  </el-dialog>
</template>

<style scoped>
.leave-guide{display:grid;grid-template-columns:1fr 1fr;gap:18px;margin-bottom:22px}.leave-guide>div{padding:20px 24px;border:1px solid var(--border,#dce5f2);border-radius:12px;background:#f3f7ff}.leave-guide b,.leave-guide span{display:block}.leave-guide span{margin-top:8px;color:#61728d;font-size:14px;line-height:1.7}.leave-details dd,.leave-note{white-space:pre-wrap;overflow-wrap:anywhere}.leave-note{margin:6px 0}.form-grid :deep(.el-date-editor){width:100%}h3{font-size:16px;margin:24px 0 20px}@media(max-width:700px){.leave-guide{grid-template-columns:1fr}}
</style>
