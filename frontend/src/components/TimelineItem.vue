<template>
  <div
    class="timeline-item d-flex align-items-start mb-3"
    :class="[
      isPost ? 'timeline-item--post' : 'timeline-item--event',
      { 'timeline-item--continued': continued, 'timeline-item--highlighted': highlighted },
    ]"
  >
    <div class="timeline-marker me-2">
      <span
        v-if="isPost && !continued"
        class="timeline-avatar"
        :style="{ backgroundColor: uiConfiguration.primaryTextColor }"
        aria-hidden="true"
      >
        {{ authorInitials }}
      </span>
      <span v-else-if="!isPost" class="timeline-dot" aria-hidden="true" />
    </div>

    <div class="timeline-content">
      <div v-if="!isPost" class="d-flex justify-content-between align-items-baseline gap-2 small">
        <span class="timeline-event-text" :style="{ color: uiConfiguration.secondaryTextColor }">
          <template v-if="eventActor">
            <strong :style="{ color: uiConfiguration.primaryTextColor }">{{ eventActor }}</strong
            >{{ item.text.slice(eventActor.length) }}
          </template>
          <template v-else>{{ item.text }}</template>
        </span>
        <TimeStamp :value="item.timestamp" format="HH:mm" :muted="true" />
      </div>

      <template v-else>
        <div
          v-if="!continued"
          class="d-flex justify-content-between align-items-center gap-2 small"
        >
          <div class="timeline-meta text-truncate">
            <strong :style="{ color: uiConfiguration.primaryTextColor }">{{ authorName }}</strong>
            <TimeStamp class="ms-2" :value="item.creationDate" format="HH:mm" :muted="true" />
          </div>
          <!-- Plain text: the message's coloured left border already shows the channel -->
          <span
            class="timeline-channel text-truncate"
            :style="{ color: uiConfiguration.secondaryTextColor }"
            :title="channel.title"
            data-test="timeline-channel"
          >
            <i
              :class="isRequestWide ? 'bi bi-people' : 'bi bi-lock'"
              class="me-1"
              aria-hidden="true"
            />{{ channel.name }}
          </span>
        </div>

        <div
          class="timeline-message"
          :class="[
            isRequestWide ? 'timeline-message--request-wide' : 'timeline-message--private',
            { 'mt-1': !continued },
          ]"
        >
          <div
            :style="{ color: uiConfiguration.secondaryTextColor }"
            v-html="formatText(item.text)"
          />
          <div v-if="item.tags?.length" class="d-flex flex-wrap gap-1 mt-2">
            <UiBadge
              v-for="tag in item.tags"
              :key="tag.key"
              class="timeline-tag"
              :style="{
                color: uiConfiguration.primaryTextColor,
                borderColor: uiConfiguration.primaryTextColor,
              }"
              :title="tag.description"
              data-bs-toggle="tooltip"
            >
              {{ tag.name }}
            </UiBadge>
          </div>
        </div>
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import UiBadge from '@/components/ui/UiBadge.vue'
import TimeStamp from '@/components/ui/TimeStamp.vue'

const props = defineProps({
  item: {
    type: Object,
    required: true,
    default: () => ({ type: '', text: '', createdBy: { name: '' }, timestamp: '', tags: [] }),
  },
  uiConfiguration: {
    type: Object,
    required: true,
    default: () => ({ primaryTextColor: '#000', secondaryTextColor: '#666' }),
  },
  organizations: {
    type: Object,
    default: () => ({}),
  },
  negotiation: {
    type: Object,
    required: true,
    default: () => ({ author: { id: '' } }),
  },
  // Continues the previous message (same author and channel, a few minutes later),
  // so the author, time and channel are not repeated
  continued: {
    type: Boolean,
    default: false,
  },
  // A message the user has just sent, briefly highlighted to show where it landed
  highlighted: {
    type: Boolean,
    default: false,
  },
})

const isPost = computed(() => props.item.type !== 'event')

// Event texts start with the name of whoever triggered them ("Jane Doe changed the status…"),
// so that name is shown in bold like a message's author
const eventActor = computed(() => {
  const actor = props.item.triggeredBy
  return actor && props.item.text?.startsWith(actor) ? actor : ''
})

const authorName = computed(() => props.item.createdBy?.name || 'Unknown')

const authorInitials = computed(() => {
  const words = authorName.value.trim().split(/\s+/)
  const first = words[0]?.[0] ?? ''
  const last = words.length > 1 ? words[words.length - 1][0] : ''
  return (first + last).toUpperCase() || '?'
})

// The API leaves organizationId out of request-wide posts
const isRequestWide = computed(() => props.item.organizationId === undefined)

const channel = computed(() => {
  const organization = props.organizations[props.item.organizationId]
  if (props.item.organizationId && organization) {
    return {
      name: organization.name,
      title: `1:1 channel between the author and ${organization.name}`,
    }
  }
  if (props.item.personRecipient) {
    return { name: props.item.personRecipient.name, title: props.item.personRecipient.name }
  }
  return {
    name: 'Everyone in this request',
    title: 'Visible to the author, representatives and administrators',
  }
})

function formatText(text) {
  if (!text) return ''
  // Escape HTML to prevent XSS, then replace newlines with <br>
  const escapedText = text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
  return escapedText.replace(/\n/g, '<br>')
}
</script>

<style scoped>
/* Above the timeline line in NegotiationTimeline.vue, which is absolutely positioned */
.timeline-item {
  position: relative;
  z-index: 1;
}

/* Pulls a continued message up towards the one it continues (the previous item has mb-3) */
.timeline-item--continued {
  margin-top: -0.75rem;
}

/* 28px wide, so the timeline line in NegotiationTimeline.vue (left: 13px, 2px wide) runs
   through its centre */
.timeline-marker {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
}

/* An event is one line of small text, so its dot is centred on that line */
.timeline-item--event .timeline-marker {
  height: 1.3125rem;
}

/* The ring in the panel's background colour (--timeline-bg, set in NegotiationTimeline.vue)
   cuts the timeline line around the marker */
.timeline-avatar,
.timeline-dot {
  border-radius: 50%;
  box-shadow: 0 0 0 3px var(--timeline-bg, var(--bs-body-bg));
}

.timeline-avatar {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  color: #fff;
  font-size: 0.7rem;
  font-weight: 600;
}

.timeline-dot {
  width: 10px;
  height: 10px;
  background-color: var(--bs-secondary-color);
}

.timeline-content {
  flex: 1;
  min-width: 0;
}

/* Lets long event text (resource IDs, emails) wrap instead of widening the row past the panel */
.timeline-event-text {
  min-width: 0;
  overflow-wrap: anywhere;
}

/* Lets the author and time truncate instead of pushing the channel out of the panel */
.timeline-meta {
  min-width: 0;
}

.timeline-channel {
  flex-shrink: 0;
  max-width: 50%;
}

.timeline-message {
  padding: 0.5rem 0.75rem;
  border-left: 3px solid;
  border-radius: 0 var(--bs-border-radius) var(--bs-border-radius) 0;
  background-color: var(--bs-tertiary-bg);
  overflow-wrap: anywhere;
}

.timeline-message--request-wide {
  border-left-color: var(--bs-warning);
}

.timeline-message--private {
  border-left-color: var(--bs-primary);
}

.timeline-tag {
  border: 1px solid;
  font-weight: 500;
}

/* A colour fade rather than movement, so it is kept when reduced motion is preferred */
.timeline-item--highlighted .timeline-message {
  animation: timeline-highlight 2.5s ease-out;
}

@keyframes timeline-highlight {
  from {
    background-color: var(--bs-primary-bg-subtle);
  }
  to {
    background-color: var(--bs-tertiary-bg);
  }
}
</style>
