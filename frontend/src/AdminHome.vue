<script setup>
import {ref,computed,onMounted} from 'vue'
import {useRouter} from 'vue-router'
import {api} from './api'
const router=useRouter(),data=ref(null),error=ref(''),busy=ref(false)
const labels={ADMIN:'管理员',TEACHER:'教师',STUDENT:'学生'}
const quick=[['courses','课程班级'],['users','用户权限'],['settings','系统配置'],['logs','操作日志']]
const format=t=>t?new Date(t).toLocaleString('zh-CN',{hour12:false}):'—'
async function load(){busy.value=true;error.value='';try{data.value=await api.get('/admin/overview')}catch(e){error.value=e.message}finally{busy.value=false}}
onMounted(load)
const metrics=computed(()=>{
 if(!data.value)return []
 const c=data.value.counts
 return [['启用账号',c.users],['教师 / 学生',c.teachers+' / '+c.students],['课程 / 班级',c.courses+' / '+c.classes],['题库（共享 / 全部）',c.sharedQuestions+' / '+c.questions],['考试（进行中）',c.exams+'（'+c.runningExams+'）'],['已评分答卷',c.graded]]
})
</script>
<template>
 <div class="page-title"><div><div class="eyebrow">PLATFORM / 平台治理</div><h1>平台总览</h1><p>账号、组织、考试运行与审计概览。日常教学由教师端完成，管理员进入教学页面的操作会记为“代管”。</p></div><el-button :loading="busy" @click="load">刷新数据</el-button></div>
 <el-alert v-if="error" type="error" :title="error" show-icon :closable="false"/>
 <template v-if="data">
  <div class="metric-grid"><div class="metric" v-for="entry in metrics" :key="entry[0]"><span>{{entry[0]}}</span><strong>{{entry[1]}}</strong></div></div>
  <div class="dashboard-grid">
   <section class="panel"><div class="panel-heading"><h3>今日运行</h3><span>{{data.db.product}} {{data.db.version}}</span></div>
    <div class="metric-grid">
     <div class="metric"><span>登录成功</span><strong>{{data.today.loginSuccess}}</strong></div>
     <div class="metric"><span>登录失败</span><strong>{{data.today.loginFailed}}</strong></div>
     <div class="metric"><span>触发限流</span><strong>{{data.today.loginBlocked}}</strong></div>
     <div class="metric"><span>AI 调用</span><strong>{{data.today.aiCalls}}</strong></div>
    </div>
    <p class="muted small">AI 模型：{{data.ai.configured?(data.ai.model+' · 密钥来源'+(data.ai.keySource==='database'?'数据库配置':'环境变量')+' · 每教师 '+data.ai.quota+' 次 / 5 分钟'):'未配置'}}。<router-link to="/settings">前往系统配置 →</router-link></p>
   </section>
   <section class="panel quick-panel"><h3>治理入口</h3><button v-for="q in quick" :key="q[0]" @click="router.push('/'+q[0])"><span>{{q[1]}}</span><b>→</b></button></section>
  </div>
  <section class="panel"><div class="panel-heading"><h3>最近操作</h3><router-link to="/logs">查看全部 →</router-link></div>
   <el-table :data="data.recentLogs"><el-table-column label="时间" min-width="165"><template #default="{row}">{{format(row.created_ms)}}</template></el-table-column><el-table-column label="操作人" min-width="120"><template #default="{row}">{{row.display_name||row.username||'系统/匿名'}}</template></el-table-column><el-table-column label="角色" width="150"><template #default="{row}">{{labels[row.actor_role]||'系统'}}<el-tag v-if="row.proxy" size="small" type="warning" style="margin-left:4px">代管</el-tag></template></el-table-column><el-table-column prop="action" label="操作" min-width="140"/><el-table-column prop="detail" label="详情" min-width="180"/></el-table>
  </section>
 </template>
</template>
