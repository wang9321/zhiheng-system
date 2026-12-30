<script setup>
import {ref,computed,onMounted} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api} from './api'
const cfg=ref(null),overview=ref(null),error=ref(''),loading=ref(false),saving=ref(false)
const form=ref({baseUrl:'',model:'',apiKey:'',quota:30,clearKey:false})
const sourceLabels={database:'数据库配置',environment:'环境变量',none:'未配置'}
async function load(){loading.value=true;error.value='';try{const [c,o]=await Promise.all([api.get('/admin/ai-config'),api.get('/admin/overview')]);cfg.value=c;overview.value=o;form.value={baseUrl:c.override.baseUrl||'',model:c.override.model||'',apiKey:'',quota:c.quota,clearKey:false}}catch(e){error.value=e.message}finally{loading.value=false}}
onMounted(load)
async function save(){saving.value=true;try{cfg.value=await api.put('/admin/ai-config',{...form.value});ElMessage.success('AI 配置已保存，立即生效');form.value={baseUrl:cfg.value.override.baseUrl||'',model:cfg.value.override.model||'',apiKey:'',quota:cfg.value.quota,clearKey:false}}catch(e){ElMessage.error(e.message)}finally{saving.value=false}}
async function reset(){try{await ElMessageBox.confirm('将清除数据库中的 AI 配置，改用环境变量（AI_BASE_URL / AI_API_KEY / AI_MODEL）。','恢复环境变量');cfg.value=await api.put('/admin/ai-config',{resetToEnv:true});ElMessage.success('已恢复环境变量配置');await load()}catch(e){if(e!=='cancel'&&e?.message)ElMessage.error(e.message)}}
const envSummary=computed(()=>{if(!cfg.value)return '';const e=cfg.value.env;return '环境变量：模型 '+(e.model||'未设置')+' · 地址 '+(e.baseUrl||'未设置')+' · 密钥 '+(e.hasKey?'已设置':'未设置')})
</script>
<template>
 <div class="page-title"><div><div class="eyebrow">SYSTEM / 系统配置</div><h1>系统配置</h1><p>集中管理大模型接入参数与调用配额，修改后立即生效，无需重启。仅管理员可访问。</p></div><el-button :loading="loading" @click="load">刷新</el-button></div>
 <el-alert v-if="error" type="error" :title="error" show-icon :closable="false"/>
 <template v-if="cfg">
  <div class="metric-grid">
   <div class="metric"><span>AI 状态</span><strong>{{cfg.configured?'已配置':'未配置'}}</strong><small>当前模型：{{cfg.model||'—'}}</small></div>
   <div class="metric"><span>配置来源</span><strong>{{sourceLabels[cfg.source]}}</strong><small>密钥来源：{{sourceLabels[cfg.keySource]}}</small></div>
   <div class="metric"><span>每教师配额</span><strong>{{cfg.quota}} 次</strong><small>每 5 分钟窗口</small></div>
   <div class="metric"><span>数据库</span><strong>{{overview?.db?.product||'—'}}</strong><small>{{overview?.db?.version||''}}</small></div>
  </div>
  <div class="dashboard-grid">
   <section class="panel"><div class="panel-heading"><h3>大模型接入配置</h3><span>数据库配置覆盖环境变量</span></div>
    <el-form label-position="top">
     <el-form-item label="接口地址 Base URL"><el-input v-model="form.baseUrl" :placeholder="cfg.env.baseUrl||'https://api.example.com/v1'"/><small class="muted">留空表示不保存数据库覆盖，使用环境变量；仅允许 HTTPS 或本机 HTTP。</small></el-form-item>
     <el-form-item label="模型名称"><el-input v-model="form.model" :placeholder="cfg.env.model||'例如 deepseek-chat'"/><small class="muted">留空表示使用环境变量中的模型。</small></el-form-item>
     <el-form-item label="API Key"><el-input v-model="form.apiKey" type="password" show-password :placeholder="cfg.keySource==='database'?'数据库中已配置，留空保持不变':(cfg.env.hasKey?'环境变量中已配置，填写将保存到数据库':'尚未配置')"/><el-checkbox v-model="form.clearKey" style="margin-top:6px">清除数据库中的密钥（回退环境变量）</el-checkbox></el-form-item>
     <el-form-item label="每教师调用配额（次 / 5 分钟）"><el-input-number v-model="form.quota" :min="1" :max="500"/></el-form-item>
     <div class="actions"><el-button type="primary" :loading="saving" @click="save">保存配置</el-button><el-button @click="reset">恢复环境变量配置</el-button></div>
    </el-form>
   </section>
   <section class="panel"><h3>说明</h3>
    <p class="muted small">{{envSummary}}</p>
    <ul class="muted small" style="padding-left:18px;line-height:1.9">
     <li>API Key 只写不读：保存后任何接口都不会返回明文，仅显示“已配置”。</li>
     <li>数据库中的密钥以明文存于本机 <code>system_config</code> 表，请限制数据库账号权限并做好备份保护。</li>
     <li>配额按教师账号计数，超出后接口返回 429 并提示稍后重试；管理员与教师共用同一配额策略。</li>
     <li>教师端仅显示“是否已配置、当前模型与本窗口剩余次数”，不能查看地址与密钥。</li>
     <li>恢复环境变量配置会清除数据库中的地址、模型、密钥与配额覆盖。</li>
    </ul>
   </section>
  </div>
 </template>
</template>
