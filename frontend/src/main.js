import {createApp} from 'vue'
import {createPinia} from 'pinia'
import {createRouter,createWebHashHistory} from 'vue-router'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import './style.css'
import App from './App.vue'
const Empty={template:'<span />'}
const routes=['dashboard','courses','settings','bank','papers','exams','review','analytics','knowledge','learning','users','logs','account','login'].map(name=>({path:'/'+name,name,component:Empty}))
routes.push({path:'/',redirect:'/dashboard'},{path:'/take/:id',name:'take',component:Empty})
const router=createRouter({history:createWebHashHistory(),routes})
createApp(App).use(createPinia()).use(router).use(ElementPlus,{locale:zhCn}).mount('#app')
