<script setup lang="ts">
import { computed, ref, watch } from "vue";

const props = withDefaults(
  defineProps<{
    fullName: string;
    username: string;
    avatarVersion?: number | null;
    decorative?: boolean;
  }>(),
  { avatarVersion: null, decorative: false },
);

const imageFailed = ref(false);
const initial = computed(
  () =>
    props.fullName.trim().slice(0, 1) ||
    props.username.trim().slice(0, 1).toUpperCase() ||
    "用",
);
const avatarUrl = computed(() =>
  props.avatarVersion
    ? `/api/auth/me/avatar?v=${encodeURIComponent(props.avatarVersion)}`
    : "",
);

watch(
  () => props.avatarVersion,
  () => {
    imageFailed.value = false;
  },
);
</script>

<template>
  <img
    v-if="avatarUrl && !imageFailed"
    class="user-avatar-image"
    :src="avatarUrl"
    :alt="decorative ? '' : `${fullName}的头像`"
    @error="imageFailed = true"
  />
  <span
    v-else
    class="user-avatar-fallback"
    :aria-hidden="decorative || undefined"
    :role="decorative ? undefined : 'img'"
    :aria-label="decorative ? undefined : `${fullName}的默认头像`"
  >{{ initial }}</span>
</template>

<style scoped>
.user-avatar-image,
.user-avatar-fallback {
  flex: 0 0 auto;
  overflow: hidden;
}

.user-avatar-image {
  object-fit: cover;
}
</style>
