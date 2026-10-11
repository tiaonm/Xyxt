import {createRouter,createWebHistory} from 'vue-router'
import {initialize,state} from './state'
export const router=createRouter({history:createWebHistory(),scrollBehavior:(_to,_from,saved)=>saved||{top:0},routes:[
  {path:'/login',component:()=>import('./views/LoginView.vue'),meta:{public:true,title:'登录'}},
  {path:'/',component:()=>import('./views/DashboardView.vue'),meta:{title:'工作台'}},
  {path:'/student/leaves',component:()=>import('./views/LeaveView.vue'),meta:{role:'STUDENT',title:'我的请假'}},
  {path:'/teacher/leaves',component:()=>import('./views/LeaveView.vue'),meta:{role:'TEACHER',title:'请假审批'}},
  {path:'/admin/leaves',component:()=>import('./views/LeaveView.vue'),meta:{role:'ADMIN',title:'请假管理'}},
  {path:'/term',component:()=>import('./views/TermView.vue'),meta:{title:'学期详情'}},
  {path:'/student/term',component:()=>import('./views/TermView.vue'),meta:{role:'STUDENT',title:'学习安排'}},
  {path:'/teacher/term',component:()=>import('./views/TermView.vue'),meta:{role:'TEACHER',title:'教学安排'}},
  {path:'/admin/term',component:()=>import('./views/TermView.vue'),meta:{role:'ADMIN',title:'学期管理'}},
  {path:'/profile',component:()=>import('./views/ProfileView.vue'),meta:{title:'个人中心'}},
  {path:'/notifications',component:()=>import('./views/NotificationsView.vue'),meta:{title:'通知中心'}},
  {path:'/admin/catalog/:resource',component:()=>import('./views/CatalogView.vue'),meta:{role:'ADMIN',title:'基础资料'}},
  {path:'/admin/offerings',component:()=>import('./views/OfferingsView.vue'),meta:{role:'ADMIN',title:'教学安排'}},
  {path:'/admin/records/:kind',component:()=>import('./views/RecordsView.vue'),meta:{role:'ADMIN',title:'数据查询'}},
  {path:'/teacher/offerings',component:()=>import('./views/TeachingView.vue'),meta:{role:'TEACHER',title:'我的授课'}},
  {path:'/teacher/enrollments',component:()=>import('./views/TeacherEnrollmentsView.vue'),meta:{role:'TEACHER',title:'授课人次明细'}},
  {path:'/teacher/offerings/:id',component:()=>import('./views/GradeEditorView.vue'),meta:{role:'TEACHER',title:'成绩与名单'}},
  {path:'/student/courses',component:()=>import('./views/CoursesView.vue'),meta:{role:'STUDENT',title:'选课中心'}},
  {path:'/student/recommendations',component:()=>import('./views/CoursesView.vue'),meta:{role:'STUDENT',title:'课程推荐'}},
  {path:'/student/records/:kind',component:()=>import('./views/RecordsView.vue'),meta:{role:'STUDENT',title:'我的学习'}},
  {path:'/student/insights',component:()=>import('./views/InsightsView.vue'),meta:{role:'STUDENT',title:'学业进度'}},
  {path:'/timetable',component:()=>import('./views/TimetableView.vue'),meta:{title:'我的课表'}},
  {path:'/:pathMatch(.*)*',redirect:'/'}
]})
router.beforeEach(async to=>{await initialize();if(!state.user&&!to.meta.public)return '/login';if(state.user&&to.path==='/login')return '/';if(state.user?.mustChangePassword&&to.path!=='/profile')return '/profile';if(to.meta.role&&to.meta.role!==state.user?.role)return '/';if(to.path==='/timetable'&&state.user?.role==='ADMIN')return '/';document.title=`${to.meta.title||'工作台'} · 校园教务`})
