<template>
  <div>
    <div v-if="selectedChannelName" class="mt-2">
      <UiBadge
        :class="channelId === 'public' ? 'bg-warning rounded-pill' : 'bg-primary rounded-pill'"
        :icon="channelId === 'public' ? 'bi bi-people-fill' : 'bi bi-lock-fill'"
      >
        Channel: {{ selectedChannelName }}
      </UiBadge>
      <div class="text-muted small mt-1">
        {{ channelVisibilityMessage }}
      </div>
    </div>
    <select
      id="recipient"
      v-model="channelId"
      class="form-select form-select-sm w-50 mb-3 mt-2"
      :style="{ color: uiConfiguration.primaryTextColor }"
    >
      <option disabled selected value="">-- Select channel --</option>
      <option value="public">Everyone in this request</option>
      <optgroup label="1:1 channels">
        <option
          v-for="recipient in recipients"
          :key="recipient.id"
          :value="recipient.id"
          :disabled="!negotiation.privatePostsEnabled"
        >
          Author &amp; {{ recipient.name }}
        </option>
      </optgroup>
    </select>
  </div>
</template>

<script setup>
import UiBadge from '@/components/ui/UiBadge.vue'
defineProps({
  selectedChannelName: String,
  channelVisibilityMessage: String,
  negotiation: {
    type: Object,
    required: true,
    default: () => ({ privatePostsEnabled: false }),
  },
  recipients: {
    type: Array,
    default: () => [],
  },
  uiConfiguration: {
    type: Object,
    required: true,
    default: () => ({ primaryTextColor: '#000' }),
  },
})

const channelId = defineModel('channelId', { type: String, default: '' })
</script>
