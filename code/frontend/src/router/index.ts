import { createRouter, createWebHistory } from 'vue-router'

import { authState, restoreSession } from '@/api/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/',
      redirect: '/applications',
    },
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true },
    },
    {
      path: '/applications',
      name: 'applications',
      component: () => import('@/views/ApplicationsView.vue'),
    },
    {
      path: '/applications/new',
      name: 'new-application',
      component: () => import('@/views/NewApplicationView.vue'),
    },
    {
      path: '/applications/:id',
      name: 'application-detail',
      component: () => import('@/views/ApplicationDetailView.vue'),
    },
    {
      path: '/tasks',
      name: 'tasks',
      component: () => import('@/views/TasksView.vue'),
    },
  ],
})

router.beforeEach(async (to) => {
  if (!authState.ready) await restoreSession()
  if (!to.meta.public && !authState.user) return { name: 'login', query: { redirect: to.fullPath } }
  if (to.name === 'login' && authState.user) return { name: 'applications' }
  return true
})

export default router
