<script setup lang="ts">
import AppIcon from '../components/AppIcon.vue'
const tabs = [
  { path: 'users', title: '用户与权限', icon: 'directory' },
  { path: 'skills', title: 'Skill 管理', icon: 'puzzle' },
  { path: 'model', title: '模型配置', icon: 'cpu' },
  { path: 'audit', title: '审计日志', icon: 'document' },
] as const
</script>
<template>
  <div class="admin">
    <aside>
      <h1>系统管理</h1>
      <nav aria-label="管理功能">
        <RouterLink v-for="tab in tabs" :key="tab.path" :to="'/admin/' + tab.path"
          ><AppIcon :name="tab.icon" />{{ tab.title }}</RouterLink
        >
      </nav>
      <p>
        <AppIcon
          name="admin"
        />管理员仅查看平台配置与脱敏审计信息，不读取业务消息正文，不能代发消息，也不进入工作台与业务会话。
      </p>
    </aside>
    <div class="content"><RouterView /></div>
  </div>
</template>
<style scoped>
.admin {
  min-height: 100%;
  display: grid;
  grid-template-columns: 212px minmax(0, 1fr);
  background: var(--color-bg-page);
  align-items: start;
}
aside {
  position: sticky;
  top: 0;
  padding: 24px 12px;
}
h1 {
  padding: 0 10px 16px;
  font-size: 18px;
}
nav {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
nav a {
  justify-content: flex-start;
  height: 38px;
  padding: 0 10px;
  border-radius: 9px;
  font-size: 13px;
}
nav svg {
  width: 17px;
  height: 17px;
}
nav a:hover {
  background: var(--color-bg-hover);
}
nav a[aria-current='page'] {
  background: var(--color-brand-primary-soft);
  color: var(--color-brand-primary);
  font-weight: 600;
}
p {
  border-top: 1px solid var(--color-border-default);
  margin: 20px 6px 0;
  padding: 14px 4px 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--color-text-tertiary);
}
p svg {
  width: 14px;
  height: 14px;
  margin-right: 5px;
  vertical-align: -2px;
}
.content {
  min-width: 0;
  width: 100%;
  max-width: 1120px;
  margin-inline: auto;
  padding: 12px 18px 28px;
}
@media (max-width: 1120px) {
  .admin {
    display: block;
  }
  aside {
    padding: 14px 18px 0;
    position: static;
  }
  h1 {
    padding: 0 0 8px;
  }
  nav {
    flex-direction: row;
    flex-wrap: wrap;
  }
  p {
    margin: 8px 0 0;
    padding: 8px 0 0;
  }
}
</style>
