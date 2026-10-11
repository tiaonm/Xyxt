<script setup lang="ts">
import {useRouter} from 'vue-router'
import {Calendar,DataAnalysis,School,User} from '@element-plus/icons-vue'
import LoginForm from '../components/LoginForm.vue'
import CampusIllustration from '../components/CampusIllustration.vue'
const router=useRouter()
</script>
<template>
  <main class="login-page">
    <section class="login-story">
      <div class="brand"><img src="/favicon.svg" alt=""/><div>校园教务<small>CAMPUS PORTAL</small></div></div>
      <div class="story-copy">
        <div class="eyebrow">校园学生信息管理系统</div>
        <h1>连接校园，<br>让教务更高效。</h1>
        <p>从学生档案到教学安排，<br>让课程、课表与成绩在这里有序协同。</p>
        <CampusIllustration/>
        <div class="login-features"><span><el-icon><User/></el-icon>学生档案</span><span><el-icon><Calendar/></el-icon>课程安排</span><span><el-icon><DataAnalysis/></el-icon>成绩管理</span></div>
      </div>
      <small>统一入口 · 分角色服务 · 教学信息协同</small>
    </section>
    <section class="login-side">
      <div class="login-card">
        <div class="login-symbol"><el-icon><School/></el-icon></div>
        <div class="eyebrow">ACCOUNT SIGN IN</div><h2>登录教务系统</h2>
        <p class="muted">使用学校分配的账号，进入你的工作台。</p>
        <LoginForm @success="router.replace('/')"/>
        <div class="login-note"><b>账号由学校统一管理</b><br>首次登录需修改初始密码。忘记密码或需要开通账号，请联系管理员。</div>
      </div>
      <small class="muted">校园教务平台 · 学生 / 教师 / 管理员</small>
    </section>
  </main>
</template>
