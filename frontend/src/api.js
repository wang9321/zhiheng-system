import axios from 'axios'
import {defineStore} from 'pinia'
export const api=axios.create({baseURL:'/api',timeout:70000})
api.interceptors.request.use(c=>{const token=sessionStorage.getItem('exam.token');if(token)c.headers.Authorization='Bearer '+token;return c})
api.interceptors.response.use(r=>r.data,e=>{
 if(e.response?.status===401&&!e.config?.url?.endsWith('/login')){sessionStorage.removeItem('exam.token');window.location.hash='/login'}
 return Promise.reject(new Error(e.response?.data?.message|| (e.code==='ECONNABORTED'?'请求超时，请检查服务状态':'请求失败，请检查服务连接')))
})
export const useSession=defineStore('session',{state:()=>({user:null}),actions:{
 async login(data){const result=await api.post('/login',data);sessionStorage.setItem('exam.token',result.token);this.user=result.user},
 async restore(){if(sessionStorage.getItem('exam.token'))this.user=await api.get('/me')},
 logout(){sessionStorage.removeItem('exam.token');this.user=null}
}})
