import { createApp } from 'vue'
import { createRouter, createWebHashHistory } from 'vue-router'
import App from './App.vue'
import Login from './views/Login.vue'
import Articles from './views/Articles.vue'
import Workspace from './views/Workspace.vue'
import SystemManagement from './views/SystemManagement.vue'
import { token } from './api/client'
import './styles/tokens.css'
const router = createRouter({ history: createWebHashHistory(), routes: [
 {path:'/login',component:Login}, {path:'/',redirect:'/articles'},
 {path:'/articles',component:Articles}, {path:'/:section',component:Workspace},
 {path:'/system',component:SystemManagement},
] })
router.beforeEach(to => to.path !== '/login' && !token() ? '/login' : undefined)
createApp(App).use(router).mount('#app')
