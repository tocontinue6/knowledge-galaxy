import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import { zhCn } from 'element-plus/es/locale/index'
// 自托管 Inter（仅拉丁字符，中文回落 HarmonyOS Sans / 思源黑体 / 系统字体），避免依赖外部字体 CDN
import '@fontsource/inter/latin-400.css'
import '@fontsource/inter/latin-500.css'
import '@fontsource/inter/latin-600.css'
import '@fontsource/inter/latin-700.css'
import 'element-plus/dist/index.css'
import '@/styles/tokens.css'
import App from './App.vue'
import router from './router'

const app = createApp(App)

app.use(createPinia())
app.use(router)
app.use(ElementPlus, { locale: zhCn })

app.mount('#app')
