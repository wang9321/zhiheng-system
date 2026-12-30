<script setup>
import {ref,computed,onMounted} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {api} from './api'
const courses=ref([]),users=ref([]),error=ref(''),loading=ref(false),saving=ref(false)
const courseDialog=ref(null),classDialog=ref(null),roster=ref(null),rosterStudents=ref([]),rosterPick=ref([]),rosterLoading=ref(false)
const teachers=computed(()=>users.value.filter(u=>u.role==='TEACHER'))
const allStudents=computed(()=>users.value.filter(u=>u.role==='STUDENT'&&u.active))
const enrollable=computed(()=>allStudents.value.filter(s=>!rosterStudents.value.some(r=>r.id===s.id)))

async function load(){loading.value=true;error.value='';try{const [c,u]=await Promise.all([api.get('/courses'),api.get('/users')]);courses.value=c;users.value=u}catch(e){error.value=e.message}finally{loading.value=false}}
onMounted(load)

function openCourse(c){courseDialog.value=c?{id:c.id,name:c.name,description:c.description,active:c.active}:{name:'',description:'',active:true}}
async function saveCourse(){saving.value=true;try{const c=courseDialog.value;if(c.id)await api.put('/courses/'+c.id,c);else await api.post('/courses',c);ElMessage.success('课程已保存');courseDialog.value=null;await load()}catch(e){ElMessage.error(e.message)}finally{saving.value=false}}
function openClass(course,cls){classDialog.value=cls?{id:cls.id,courseId:course.id,name:cls.name,teacherId:cls.teacher_id,active:cls.active}:{courseId:course.id,name:'',teacherId:teachers.value[0]?.id,active:true}}
async function saveClass(){saving.value=true;try{const c=classDialog.value;if(c.id)await api.put('/classes/'+c.id,c);else await api.post('/classes',c);ElMessage.success('班级已保存');classDialog.value=null;await load()}catch(e){ElMessage.error(e.message)}finally{saving.value=false}}
async function openRoster(course,cls){roster.value={...cls,courseName:course.name};rosterPick.value=[];rosterLoading.value=true;try{rosterStudents.value=await api.get('/classes/'+cls.id+'/students')}catch(e){ElMessage.error(e.message);roster.value=null}finally{rosterLoading.value=false}}
async function refreshRoster(){if(!roster.value)return;rosterStudents.value=await api.get('/classes/'+roster.value.id+'/students')}
async function addStudents(){if(!rosterPick.value.length)return;saving.value=true;try{const r=await api.post('/classes/'+roster.value.id+'/students',{studentIds:rosterPick.value});ElMessage.success('已加入 '+r.added+' 名学生');rosterPick.value=[];await Promise.all([refreshRoster(),load()])}catch(e){ElMessage.error(e.message)}finally{saving.value=false}}
async function removeStudent(s){try{await ElMessageBox.confirm('将 '+s.display_name+' 从班级移除？','移除学生');await api.delete('/classes/'+roster.value.id+'/students/'+s.id);await Promise.all([refreshRoster(),load()])}catch(e){if(e!=='cancel'&&e?.message)ElMessage.error(e.message)}}
</script>
<template>
 <div class="page-title"><div><div class="eyebrow">ORGANIZATION / 组织管理</div><h1>课程班级</h1><p>维护课程、教学班、授课教师与学生名单。教师只能看到自己负责的班级及其学生。</p></div><el-button type="primary" @click="openCourse()">＋ 新建课程</el-button></div>
 <el-alert v-if="error" type="error" :title="error" show-icon :closable="false"/>
 <div v-loading="loading">
  <el-empty v-if="!loading&&!courses.length" description="还没有课程，先创建一门课程"/>
  <section v-for="c in courses" :key="c.id" class="panel" style="margin-bottom:16px">
   <div class="panel-heading"><h3>{{c.name}} <el-tag v-if="!c.active" type="info" size="small">已停用</el-tag></h3><div class="actions"><el-button size="small" @click="openCourse(c)">编辑课程</el-button><el-button size="small" type="primary" :disabled="!c.active" @click="openClass(c)">＋ 新建班级</el-button></div></div>
   <p class="muted small" style="margin-top:-4px">{{c.description||'暂无课程描述'}}</p>
   <el-table :data="c.classes" empty-text="该课程还没有教学班">
    <el-table-column prop="name" label="教学班" min-width="180"/>
    <el-table-column label="授课教师" min-width="130"><template #default="{row}">{{row.teacher_name||'未分配'}}</template></el-table-column>
    <el-table-column prop="student_count" label="学生数" width="90"/>
    <el-table-column label="状态" width="90"><template #default="{row}"><el-tag :type="row.active?'success':'info'">{{row.active?'启用':'停用'}}</el-tag></template></el-table-column>
    <el-table-column label="操作" width="220"><template #default="{row}"><el-button link type="primary" @click="openRoster(c,row)">学生名单</el-button><el-button link type="primary" @click="openClass(c,row)">编辑</el-button></template></el-table-column>
   </el-table>
  </section>
 </div>

 <el-dialog :model-value="!!courseDialog" title="课程管理" width="min(560px, 94vw)" @close="courseDialog=null">
  <el-form v-if="courseDialog" label-position="top">
   <el-form-item label="课程名称"><el-input v-model="courseDialog.name" maxlength="120"/></el-form-item>
   <el-form-item label="课程描述"><el-input v-model="courseDialog.description" type="textarea" :rows="2" maxlength="500"/></el-form-item>
   <el-switch v-if="courseDialog.id" v-model="courseDialog.active" active-text="启用课程"/>
  </el-form>
  <template #footer><el-button @click="courseDialog=null">取消</el-button><el-button type="primary" :loading="saving" @click="saveCourse">保存</el-button></template>
 </el-dialog>

 <el-dialog :model-value="!!classDialog" title="班级管理" width="min(560px, 94vw)" @close="classDialog=null">
  <el-form v-if="classDialog" label-position="top">
   <el-form-item label="所属课程"><el-input :model-value="courses.find(c=>c.id===classDialog.courseId)?.name" disabled/></el-form-item>
   <el-form-item label="班级名称（需全局唯一，用于批量导入匹配）"><el-input v-model="classDialog.name" maxlength="120"/></el-form-item>
   <el-form-item label="授课教师"><el-select v-model="classDialog.teacherId" filterable style="width:100%"><el-option v-for="t in teachers" :key="t.id" :value="t.id" :label="t.display_name+' ('+t.username+')'+(t.active?'':' · 已停用')"/></el-select></el-form-item>
   <el-switch v-if="classDialog.id" v-model="classDialog.active" active-text="启用班级"/>
  </el-form>
  <template #footer><el-button @click="classDialog=null">取消</el-button><el-button type="primary" :loading="saving" @click="saveClass">保存</el-button></template>
 </el-dialog>

 <el-dialog :model-value="!!roster" :title="roster?('学生名单 · '+roster.name):''" width="min(720px, 94vw)" @close="roster=null">
  <template v-if="roster">
   <p class="muted small">课程：{{roster.courseName}} · 授课教师：{{roster.teacher_name||'未分配'}} · 共 {{rosterStudents.length}} 人</p>
   <div class="actions" style="margin-bottom:12px">
    <el-select v-model="rosterPick" multiple filterable collapse-tags collapse-tags-tooltip placeholder="选择要加入班级的学生" style="min-width:320px;flex:1"><el-option v-for="s in enrollable" :key="s.id" :value="s.id" :label="s.display_name+' ('+s.username+')'"/></el-select>
    <el-button type="primary" :disabled="!rosterPick.length" :loading="saving" @click="addStudents">加入班级</el-button>
   </div>
   <el-table :data="rosterStudents" v-loading="rosterLoading" max-height="360" empty-text="班级内还没有学生">
    <el-table-column prop="username" label="学号 / 账号" min-width="130"/>
    <el-table-column prop="display_name" label="姓名" min-width="120"/>
    <el-table-column label="操作" width="90"><template #default="{row}"><el-button link type="danger" @click="removeStudent(row)">移除</el-button></template></el-table-column>
   </el-table>
  </template>
 </el-dialog>
</template>
