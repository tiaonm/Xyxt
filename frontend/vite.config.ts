import {defineConfig,loadEnv} from 'vite'
import vue from '@vitejs/plugin-vue'
export default defineConfig(({mode})=>{
  const env=loadEnv(mode,process.cwd(),'')
  const target=env.CAMPUS_API_TARGET||'http://127.0.0.1:8080'
  return {plugins:[vue()],server:{port:5173,strictPort:true,proxy:{'/api':{target,changeOrigin:false}}},preview:{port:4173,strictPort:true,proxy:{'/api':{target,changeOrigin:false}}},build:{chunkSizeWarningLimit:1500}}
})
