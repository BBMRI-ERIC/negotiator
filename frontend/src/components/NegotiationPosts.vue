<template>
  <div v-if="negotiation" ref="chatPanel" class="negotiation-chat rounded border p-3 my-3">
    <h5 class="fw-bold mb-3" :style="{ color: uiConfiguration?.primaryTextColor }">
      Timeline &amp; messages
    </h5>
    <div
      ref="timelineScroller"
      class="negotiation-chat-timeline"
      data-test="negotiation-chat-timeline"
    >
      <Timeline
        :combined-items="combinedItems"
        :ui-configuration="uiConfiguration"
        :organizations="organizations"
        :highlighted-id="highlightedItemId"
      />
      <p v-if="combinedItems.length === 0" class="text-muted">
        No messages yet. Choose a channel below and send the first one.
      </p>
    </div>
    <MessageForm
      :negotiation="negotiation"
      :recipients="recipients"
      :ui-configuration="uiConfiguration"
      :file-extensions="fileExtensions"
      :is-uploading="isUploading"
      :upload-error="uploadError"
      @new-attachment="handleNewAttachment"
      @send-message="handleSendMessage"
      @clear-upload-error="uploadError = ''"
    />
  </div>
</template>

<script setup>
import { computed, onBeforeMount, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import Timeline from './NegotiationTimeline.vue'
import MessageForm from './MessageForm.vue'
import { useNegotiationPageStore } from '../store/negotiationPage.js'
import { useUiConfiguration } from '@/store/uiConfiguration.js'
import fileExtensions from '@/config/uploadFileExtensions.js'

const negotiationPageStore = useNegotiationPageStore()
const uiConfigurationStore = useUiConfiguration()

const props = defineProps({
  negotiation: Object,
  userRole: String,
  timelineEvents: Array,
  recipients: Array,
  organizations: Object,
})

const emit = defineEmits(['new_attachment'])

const posts = ref([])
const isUploading = ref(false)
const uploadError = ref('')
const uiConfiguration = computed(() => uiConfigurationStore.uiConfiguration?.theme)

const combinedItems = computed(() => {
  const events = props.timelineEvents.map((event) => ({
    ...event,
    type: 'event',
    createdAt: new Date(event.timestamp).getTime(),
    id: `event-${event.id || event.timestamp}`,
  }))
  const postsMapped = posts.value.map((post) => ({
    ...post,
    type: 'post',
    createdAt: new Date(post.creationDate).getTime(),
    id: `post-${post.id}`,
  }))
  return [...events, ...postsMapped].sort((a, b) => a.createdAt - b.createdAt)
})

onBeforeMount(() => {
  retrievePostsByNegotiationId()
})

const chatPanel = ref(null)
const timelineScroller = ref(null)

// Open on, and follow, the newest entry. Below lg the timeline doesn't scroll, so this is a no-op.
// smooth is for following a message the user has just sent; with reduced motion it jumps instead
function scrollToNewest(smooth = false) {
  const scroller = timelineScroller.value
  if (!scroller) return
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  scroller.scrollTo({
    top: scroller.scrollHeight,
    behavior: smooth && !reduceMotion ? 'smooth' : 'auto',
  })
}

// The message the user has just sent, highlighted for a moment once it appears in the timeline
const highlightedItemId = ref('')
let highlightTimer = 0

// From lg up the panel's height assumes it sits at its sticky spot under the navbar. Until the
// page is scrolled that far (on page load the title row is still above it), the panel runs below
// the screen and the sticky message form, pinned to the screen bottom, covers the end of the
// timeline. Padding the timeline by the covered part keeps the newest entry above the form; the
// padding shrinks to 0 as the panel scrolls into place.
const lgScreen = window.matchMedia('(min-width: 992px)')
let paddingFrame = 0

function updateCoveredPadding() {
  paddingFrame = 0
  const panel = chatPanel.value
  const scroller = timelineScroller.value
  if (!panel || !scroller) return
  const covered = lgScreen.matches
    ? Math.max(0, Math.ceil(panel.getBoundingClientRect().bottom - window.innerHeight))
    : 0
  const padding = `${covered}px`
  if (scroller.style.paddingBottom === padding) return
  const wasAtNewest = scroller.scrollHeight - scroller.scrollTop - scroller.clientHeight < 2
  scroller.style.paddingBottom = padding
  if (wasAtNewest) scrollToNewest()
}

// At most one update per frame, however many scroll and resize events arrive
function scheduleCoveredPadding() {
  if (!paddingFrame) paddingFrame = requestAnimationFrame(updateCoveredPadding)
}

// Content loading above or inside the panel moves its bottom without any scrolling
const resizeObserver = new ResizeObserver(scheduleCoveredPadding)

onMounted(() => {
  updateCoveredPadding()
  scrollToNewest()
  window.addEventListener('scroll', scheduleCoveredPadding, { passive: true })
  window.addEventListener('resize', scheduleCoveredPadding)
  resizeObserver.observe(document.body)
  if (chatPanel.value) resizeObserver.observe(chatPanel.value)
})

onBeforeUnmount(() => {
  window.removeEventListener('scroll', scheduleCoveredPadding)
  window.removeEventListener('resize', scheduleCoveredPadding)
  resizeObserver.disconnect()
  cancelAnimationFrame(paddingFrame)
  clearTimeout(highlightTimer)
})

// flush: 'post' runs after the new entry has been rendered, so scrollHeight already includes it
watch(
  () => combinedItems.value.length,
  () => {
    const followingSentMessage = Boolean(highlightedItemId.value)
    scrollToNewest(followingSentMessage)
    if (followingSentMessage) {
      // Matches the length of the highlight animation in TimelineItem.vue
      clearTimeout(highlightTimer)
      highlightTimer = setTimeout(() => (highlightedItemId.value = ''), 2500)
    }
  },
  { flush: 'post' },
)

async function retrievePostsByNegotiationId() {
  await negotiationPageStore.retrievePostsByNegotiationId(props.negotiation.id).then((res) => {
    posts.value = res?._embedded?.posts ?? []
  })
}

async function handleSendMessage({ message, channelId, attachment }) {
  try {
    uploadError.value = ''

    if (attachment) {
      isUploading.value = true
    }

    if (message) {
      const data = {
        organizationId: channelId !== 'public' ? channelId : null,
        text: message,
        negotiationId: props.negotiation.id,
        type: channelId === 'public' ? 'PUBLIC' : 'PRIVATE',
      }
      await negotiationPageStore.addMessageToNegotiation(data).then((post) => {
        if (post) {
          // Same id format as combinedItems
          highlightedItemId.value = `post-${post.id}`
          retrievePostsByNegotiationId()
        }
      })
    }

    if (attachment) {
      const attachmentData = {
        organizationId: channelId !== 'public' ? channelId : null,
        negotiationId: props.negotiation.id,
        attachment,
      }
      const response = await negotiationPageStore.addAttachmentToNegotiation(attachmentData)

      if (response && response.status >= 400) {
        uploadError.value =
          response.data?.detail ||
          response.data?.message ||
          `Upload failed with status ${response.status}`
      } else {
        retrievePostsByNegotiationId()
        emit('new_attachment')
      }
    }
  } catch (error) {
    console.error('Error sending message or attachment:', error)

    if (attachment) {
      uploadError.value =
        error.response?.data?.detail ||
        error.response?.data?.message ||
        'Failed to upload attachment. Please try again.'
    }
  } finally {
    isUploading.value = false
  }
}

async function handleNewAttachment() {
  await retrievePostsByNegotiationId() // Reload posts when new-attachment event is emitted
  emit('new_attachment')
}

defineExpose({ retrievePostsByNegotiationId })
</script>

<style scoped>
/* From lg up the panel sits beside the content: it stays in view while the page scrolls,
   the timeline scrolls inside it and the message form stays at the bottom */
@media (min-width: 992px) {
  .negotiation-chat {
    position: sticky;
    /* 56px is the fixed navbar (see the .body comment in App.vue) */
    top: calc(56px + 1rem);
    display: flex;
    flex-direction: column;
    max-height: calc(100vh - 56px - 2rem);
  }

  .negotiation-chat-timeline {
    flex: 1 1 auto;
    min-height: 0;
    overflow-y: auto;
  }
}
</style>
