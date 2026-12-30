import {defineConfig} from 'vite'
import vue from '@vitejs/plugin-vue'
export default defineConfig({plugins:[vue()],server:{proxy:{'/api':'http://127.0.0.1:8080'}},build:{rollupOptions:{output:{manualChunks:{vue:['vue','pinia','vue-router'],charts:['echarts'],element:['element-plus']}}}}})
