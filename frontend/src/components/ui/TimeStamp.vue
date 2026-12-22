<template>
  <span
    :class="['ui-timestamp', { 'ui-timestamp--muted': muted }, customClass]"
    :style="customStyle"
    :title="fullDate"
  >
    {{ formattedDate }}
  </span>
</template>

<script setup>
import { computed } from 'vue'
import { formatTimestampToLocalDateTime, toLocalMoment } from '@/composables/utils'

const props = defineProps({
  value: {
    type: [String, Number, Date],
    required: true,
  },
  class: {
    type: String,
    default: '',
  },
  style: {
    type: Object,
    default: () => ({}),
  },
  format: {
    type: String,
    default: '', // A moment.js format such as 'HH:mm'; empty uses DD.MM.YYYY HH:mm
  },
  muted: {
    type: Boolean,
    default: false,
  },
})

const formattedDate = computed(() => {
  if (!props.value) return 'Unknown date'
  return props.format
    ? toLocalMoment(props.value).format(props.format)
    : formatTimestampToLocalDateTime(props.value)
})

const fullDate = computed(() => {
  if (!props.value) return ''
  const date = new Date(props.value)
  return date.toLocaleString()
})

const customClass = computed(() => props.class)
const customStyle = computed(() => props.style)
</script>

<style scoped>
.ui-timestamp {
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.ui-timestamp--muted {
  color: #3c3c3d;
  opacity: 0.8;
}
</style>
