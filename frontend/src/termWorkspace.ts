import type {User} from './state'
import type {Row} from './api'

export const termWorkspaces={
  STUDENT:{label:'我的学习计划',title:'选课与学习日程',path:'/student/term',action:'查看学习安排',description:'查看选退课期限、学分要求和学习入口，提前安排本学期修读。',timelineTitle:'我的选课日程',hint:'选退课还需满足学期状态、课程资格、名额与时间冲突检查。',empty:'暂无可查看的学习学期，请联系教务老师'},
  TEACHER:{label:'我的教学任务',title:'授课与成绩安排',path:'/teacher/term',action:'查看教学安排',description:'查看本人授课任务、学生名单与录分时间，安排本学期教学工作。',timelineTitle:'教学与录分日程',hint:'学生选退课会影响授课名单；录分和发布还需满足开课班状态、成绩完整性及权限要求。',empty:'暂无可查看的教学学期，请联系教务老师'},
  ADMIN:{label:'学期运行管理',title:'教务运行与配置',path:'/admin/term',action:'进入学期管理',description:'查看全校教学运行与成绩工作，维护学期窗口、节次及教学规则。',timelineTitle:'教务业务窗口',hint:'业务窗口由学期计划统一管理；修改、关闭或归档时，系统会校验现有课程和成绩数据。',empty:'尚未配置学期，请先建立学期计划'}
} as const

export function termMilestones(role:User['role'],term?:Row){
  const entries=role==='TEACHER'?
    [['教学开始','startDate'],['学生退课截止','dropEnd'],['成绩录入开始','gradingStart']]:
    role==='ADMIN'?
    [['开放选课','selectionStart'],['结束选课','selectionEnd'],['结束退课','dropEnd'],['开放录分','gradingStart']]:
    [['选课开始','selectionStart'],['选课截止','selectionEnd'],['退课截止','dropEnd']]
  return entries.map(([label,key])=>({label:label!,value:term?.[key!],dateOnly:key==='startDate'}))
}
