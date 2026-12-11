<template>
  <div
    v-if="combinedItems.length"
    class="timeline mb-3 position-relative"
    :style="{ '--timeline-bg': uiConfiguration?.appBackgroundColor }"
  >
    <div class="position-relative" style="min-height: 100%">
      <div
        class="timeline-line position-absolute mt-3"
        style="
          width: 2px;
          top: 0;
          bottom: 0;
          left: 13px;
          background-color: var(--bs-border-color);
          z-index: 0;
        "
      ></div>
      <template v-for="entry in entries" :key="entry.item.id">
        <div v-if="entry.dayLabel" class="timeline-day small" data-test="timeline-day">
          {{ entry.dayLabel }}
        </div>
        <TimelineItem
          :item="entry.item"
          :continued="entry.continued"
          :highlighted="entry.item.id === highlightedId"
          :ui-configuration="uiConfiguration"
          :organizations="organizations"
          :negotiation="negotiation"
        />
      </template>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import moment from 'moment'
import TimelineItem from './TimelineItem.vue'
import { toLocalMoment } from '@/composables/utils'

const props = defineProps({
  combinedItems: Array,
  uiConfiguration: Object,
  organizations: Object,
  negotiation: Object,
  // Id of the item to highlight briefly, e.g. the message the user has just sent
  highlightedId: {
    type: String,
    default: '',
  },
})

// A message continues the previous one when it has the same author and channel
// and follows it within this many minutes
const GROUP_WINDOW_MINUTES = 5

// Each item with the day label to show above it (when it starts a new day)
// and whether it continues the previous message
const entries = computed(() => {
  let previous = null
  return props.combinedItems.map((item) => {
    const time = toLocalMoment(item.type === 'event' ? item.timestamp : item.creationDate)
    const startsDay = !previous || !time.isSame(previous.time, 'day')
    const entry = {
      item,
      time,
      dayLabel: startsDay ? formatDay(time) : '',
      continued: !startsDay && continuesPrevious(previous, item, time),
    }
    previous = entry
    return entry
  })
})

function continuesPrevious(previous, item, time) {
  const previousItem = previous.item
  return (
    previousItem.type !== 'event' &&
    item.type !== 'event' &&
    Boolean(item.createdBy?.id) &&
    previousItem.createdBy?.id === item.createdBy.id &&
    previousItem.organizationId === item.organizationId &&
    previousItem.personRecipient?.id === item.personRecipient?.id &&
    time.diff(previous.time, 'minutes', true) <= GROUP_WINDOW_MINUTES
  )
}

function formatDay(time) {
  const today = moment()
  if (time.isSame(today, 'day')) return 'Today'
  if (time.isSame(today.clone().subtract(1, 'day'), 'day')) return 'Yesterday'
  return time.format(time.isSame(today, 'year') ? 'D MMM' : 'D MMM YYYY')
}
</script>

<style scoped>
/* Sits above the timeline line; its background hides the line behind it */
.timeline-day {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  gap: 0.5rem;
  margin-bottom: 0.75rem;
  background-color: var(--timeline-bg, var(--bs-body-bg));
  color: var(--bs-secondary-color);
  font-weight: 600;
}

.timeline-day::before,
.timeline-day::after {
  content: '';
  flex: 1;
  border-top: 1px solid var(--bs-border-color);
}
</style>
