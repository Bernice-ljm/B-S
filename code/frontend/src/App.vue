<script setup lang="ts">
import { ElConfigProvider } from "element-plus";
import zhCn from "element-plus/es/locale/lang/zh-cn";
import AppLayout from "@/layouts/AppLayout.vue";
</script>

<template>
  <el-config-provider :locale="zhCn">
    <AppLayout />
  </el-config-provider>
</template>
