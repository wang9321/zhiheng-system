<script setup>
import {ref,computed,onMounted,onBeforeUnmount,watch} from 'vue'
import {useRouter} from 'vue-router'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api} from './api'
const props=defineProps({attemptId:{type:[Number,String],required:true}})
const router=useRouter(),exam=ref(null),answers=ref({}),current=ref(0),clock=ref(Date.now()),offset=ref(0),sync=ref('加载中'),dirty=ref(false),busy=ref(false),error=ref('')
let timer,saveTicker,loading=false,request=null,ended=false
const remaining=computed(()=>Math.max(0,Math.ceil(((exam.value?.deadlineMs??0)-clock.value-offset.value)/1000)))
const timeText=computed(()=>[Math.floor(remaining.value/3600),Math.floor(remaining.value%3600/60),remaining.value%60].map(x=>String(x).padStart(2,'0')).join(':'))
const items=computed(()=>exam.value?.questions||[]),q=computed(()=>items.value[current.value]),filled=computed(()=>Object.values(answers.value).filter(v=>typeof v==='string'&&v.trim()).length)
const editable=computed(()=>exam.value?.state==='IN_PROGRESS'&&!ended)
const statusText=computed(()=>editable.value?'答题进度自动保存，结束时由服务器自动交卷。':exam.value?.released?'成绩已公布，可查看评分详情。':exam.value?.state==='SUBMITTED'?'已交卷：含主观题待老师复核，复核后老师统一发布成绩。':'答卷已批阅，等待老师发布成绩。')
const optionLetter=i=>String.fromCharCode(65+i)
const typeLabels={SINGLE:'单选题',MULTIPLE:'多选题',TRUE_FALSE:'判断题',SUBJECTIVE:'主观题'}
function set(v){if(!editable.value||busy.value)return;answers.value[q.value.id]=Array.isArray(v)?v.slice().sort().join(''):v;dirty.value=true;sync.value='尚未保存'}
async function load(){if(loading)return;loading=true;try{const result=await api.get('/attempts/'+props.attemptId);exam.value=result;offset.value=result.serverMs-Date.now();answers.value=Object.fromEntries(result.questions.map(x=>[x.id,x.response||'']));sync.value='已同步';dirty.value=false;if(result.state!=='IN_PROGRESS')ended=true}catch(e){error.value=e.message}finally{loading=false}}
async function save(){if(!editable.value||!dirty.value||busy.value||request)return;const snapshot={...answers.value};dirty.value=false;sync.value='保存中…';request=api.put('/attempts/'+props.attemptId+'/answers',{answers:snapshot});try{const r=await request;if(!r.saved){ended=true;await load()}else sync.value=dirty.value?'尚未保存':'已保存 '+new Date().toLocaleTimeString()}catch(e){dirty.value=true;sync.value='保存失败，请检查网络'}finally{request=null}}
async function submit(auto=false){if(!editable.value||busy.value)return;if(!auto){try{await ElMessageBox.confirm('交卷后无法修改答案，确认提交？','提交试卷',{type:'warning'})}catch{return}}
 busy.value=true;try{if(request)await request.catch(()=>{});const r=await api.post('/attempts/'+props.attemptId+'/submit',{answers:{...answers.value}});ended=true;dirty.value=false;await load();ElMessage.success(r.saved?'交卷成功':'考试已结束，服务器已处理交卷')}catch(e){ElMessage.error(e.message);sync.value='提交失败，请重试'}finally{busy.value=false}}
function warn(e){if(editable.value&&dirty.value){e.preventDefault();e.returnValue=''}}
onMounted(async()=>{await load();timer=setInterval(()=>{clock.value=Date.now();if(editable.value&&remaining.value===0)submit(true)},1000);saveTicker=setInterval(save,1500);window.addEventListener('beforeunload',warn)})
onBeforeUnmount(()=>{clearInterval(timer);clearInterval(saveTicker);window.removeEventListener('beforeunload',warn);if(dirty.value)save()})
</script>
<template>
 <el-alert v-if="error" type="error" :title="error" :closable="false"/>
 <div v-if="exam" class="take">
  <div class="page-title"><div><div class="eyebrow">EXAM ROOM / 在线考场</div><h1>{{exam.title}}</h1><p>{{statusText}}</p></div><div v-if="editable" class="timer" :class="{urgent:remaining<300}">剩余时间<strong>{{timeText}}</strong></div><el-button v-else @click="router.push('/exams')">返回考试列表</el-button></div>
  <div v-if="exam.released" class="banner">最终成绩 <b>{{exam.score}}</b> 分</div>
  <div v-else-if="!editable" class="banner">已交卷，等待老师{{exam.state==='SUBMITTED'?'复核主观题并':''}}发布成绩：发布后这里会显示得分、参考答案与评分要点。</div>
  <div class="exam-layout"><section class="panel question-panel" v-if="q">
   <div class="panel-heading"><el-tag>{{typeLabels[q.type]}}</el-tag><span>第 {{current+1}} / {{items.length}} 题 · {{q.points}} 分</span></div>
   <h2>{{q.stem}}</h2>
   <el-input v-if="q.type==='SUBJECTIVE'" :model-value="answers[q.id]" @update:model-value="set" type="textarea" :rows="8" maxlength="10000" show-word-limit placeholder="请在这里输入你的答案" :disabled="!editable||busy"/>
   <el-checkbox-group v-else-if="q.type==='MULTIPLE'" :model-value="(answers[q.id]||'').split('').filter(Boolean)" @update:model-value="set" :disabled="!editable||busy" class="choices"><el-checkbox v-for="(o,i) in q.options" :key="i" :value="optionLetter(i)" border>{{optionLetter(i)}}. {{o}}</el-checkbox></el-checkbox-group>
   <el-radio-group v-else :model-value="answers[q.id]" @update:model-value="set" :disabled="!editable||busy" class="choices"><el-radio v-for="(o,i) in q.options" :key="i" :value="optionLetter(i)" border>{{optionLetter(i)}}. {{o}}</el-radio></el-radio-group>
   <div v-if="exam.released" class="feedback"><b>得分 {{q.score}} / {{q.points}}</b><p>参考答案：{{q.answer}}</p><p v-if="q.rubric">评分要点：{{q.rubric}}</p><p>{{q.reviewReason}}</p></div>
   <div class="actions spread"><el-button :disabled="current===0" @click="current--">上一题</el-button><el-button type="primary" :disabled="current===items.length-1" @click="current++">下一题</el-button></div>
  </section><aside class="panel answer-card"><h3>答题卡</h3><p>{{filled}} / {{items.length}} 已答</p><el-progress :percentage="items.length?Math.round(filled/items.length*100):0" :show-text="false"/><div class="number-grid"><button v-for="(item,i) in items" :key="item.id" :class="{selected:i===current,answered:!!answers[item.id]}" @click="current=i">{{i+1}}</button></div><small>{{sync}}</small><el-button v-if="editable" type="primary" size="large" :loading="busy" @click="submit()">提交试卷</el-button></aside></div>
 </div>
</template>
