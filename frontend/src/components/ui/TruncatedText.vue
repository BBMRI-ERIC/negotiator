<template>
  <div>
    <div
      ref="textElement"
      :class="['ui-truncated-text', { 'ui-truncated-text--clamped': !expanded }]"
      :style="{ WebkitLineClamp: lines }"
    >
      <slot />
    </div>
    <button
      v-if="expanded || isOverflowing"
      type="button"
      class="btn btn-link btn-sm p-0"
      :style="{ color: linksColor }"
      :aria-expanded="expanded"
      @click="expanded = !expanded"
    >
      {{ expanded ? 'Show less' : 'Show more' }}
    </button>
  </div>
</template>

<script setup>
import { ref, computed } from 'vue'
import { useResizeObserver } from '@vueuse/core'
import { TRUNCATED_TEXT_LINES } from '@/config/consts.js'
import { useUiConfiguration } from '@/store/uiConfiguration.js'

defineProps({
  lines: { type: Number, default: TRUNCATED_TEXT_LINES },
})

const textElement = ref(null)
const expanded = ref(false)
const isOverflowing = ref(false)
const uiConfigurationStore = useUiConfiguration()

const primaryColor = computed(
  () => uiConfigurationStore.uiConfiguration?.theme?.primaryColor || '#26336B',
)
const linksColor = computed(
  () => uiConfigurationStore.uiConfiguration?.theme?.linksColor || primaryColor.value,
)

function measureOverflow() {
  if (expanded.value) return
  isOverflowing.value = textElement.value.scrollHeight > textElement.value.clientHeight
}

useResizeObserver(textElement, measureOverflow)
</script>

<style scoped>
.ui-truncated-text--clamped {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
</style>
