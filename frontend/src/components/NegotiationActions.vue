<template>
  <div class="d-flex flex-wrap align-items-center gap-2 v-step-negotiation-7">
    <!-- Lifecycle actions are the main thing to act on, so they stay visible. Outlined, so the
         filled status badge stays the one solid colour in the header; the outline colour still
         marks approving vs declining -->
    <template v-if="negotiation.status !== 'DRAFT' && possibleEvents.length > 0">
      <PrimaryButton
        v-for="event in possibleEvents"
        :key="event.label"
        :backgroundColor="getButtonColor(event.label).replace('btn-', 'btn-outline-')"
        :size="'sm'"
        data-bs-toggle="modal"
        data-bs-target="#abandonModal"
        data-test="negotiation-lifecycle-button"
        @click="emit('assign-status', event)"
      >
        <i :class="getButtonIcon(event.label)" />
        {{ event.label }}
      </PrimaryButton>
    </template>
    <button
      v-else-if="canDelete()"
      type="button"
      class="btn btn-sm btn-outline-danger"
      data-bs-toggle="modal"
      data-bs-target="#negotiationDeleteModal"
      data-test="negotiation-delete-button"
    >
      <i class="bi bi-trash" /> DELETE
    </button>

    <div v-if="hasMenuItems" class="dropdown">
      <button
        type="button"
        class="btn btn-sm btn-outline-primary v-step-negotiation-8"
        data-bs-toggle="dropdown"
        aria-expanded="false"
        aria-label="More actions"
        title="More actions"
        data-test="negotiation-actions-menu"
      >
        <i class="bi bi-three-dots" />
      </button>
      <ul class="dropdown-menu dropdown-menu-end negotiation-actions-menu">
        <li v-if="pdfExportEnabled" class="px-3 py-1">
          <PDFButton
            id="pdf-button"
            :negotiation-pdf-data="negotiation"
            data-test="pdf-button"
            text="Download PDF"
            :include-attachments="false"
          />
        </li>
        <li v-if="pdfExportEnabled" class="px-3 py-1">
          <PDFButton
            id="merged-pdf-button"
            :negotiation-pdf-data="negotiation"
            data-test="merged-pdf-button"
            text="Download PDF with attachments"
            badge-text="Beta"
            badge-type="warning"
            :include-attachments="true"
          />
        </li>
        <li v-for="link in summaryLinks" :key="link.href" class="px-3 py-1">
          <a
            class="cursor-pointer text-decoration-none"
            :style="{ color: uiConfiguration.primaryTextColor }"
            @click="emit('download-attachment-from-link', link.href)"
            ><i class="bi bi-filetype-pdf" /> {{ link.title }}</a
          >
        </li>
        <li v-if="hasDownloads && isAuthorOrAdmin"><hr class="dropdown-divider" /></li>
        <li v-if="isAuthorOrAdmin" class="px-3 py-1">
          <TransferButton
            :negotiation-id="negotiation.id"
            @transfer-negotiation="emit('transfer-negotiation', $event)"
          />
        </li>
        <li v-if="collaboratorsEnabled && isAuthorOrAdmin" class="px-3 py-1">
          <AddCollaboratorButton
            :negotiation-id="negotiation.id"
            @collaborator-added="emit('collaborator-added', $event)"
          />
        </li>
      </ul>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import PrimaryButton from '@/components/ui/buttons/PrimaryButton.vue'
import PDFButton from '@/components/PDFButton.vue'
import TransferButton from '@/components/TransferButton.vue'
import AddCollaboratorButton from '@/components/AddCollaboratorButton.vue'
import { getButtonColor, getButtonIcon } from '../composables/utils.js'
import { useUserStore } from '../store/user.js'
import { useFeatureFlags } from '@/composables/useFeatureFlags.js'

const { pdfExportEnabled, collaborators: collaboratorsEnabled } = useFeatureFlags()

const props = defineProps({
  negotiation: { type: Object, required: true },
  possibleEvents: { type: Array, required: true },
  uiConfiguration: { type: Object, required: true },
  canDelete: { type: Function, required: true },
  isAdmin: { type: Boolean, default: false },
})

const emit = defineEmits([
  'assign-status',
  'download-attachment-from-link',
  'transfer-negotiation',
  'collaborator-added',
])

const userStore = useUserStore()

const isAuthorOrAdmin = computed(() => {
  const subjectId = userStore.userInfo?.subjectId
  return props.isAdmin || (Boolean(subjectId) && subjectId === props.negotiation.author?.subjectId)
})

// "Requirement summary" PDFs that the backend offers as links on the negotiation
const summaryLinks = computed(() =>
  Object.entries(props.negotiation._links ?? {})
    .filter(([key]) => key.startsWith('Requirement summary'))
    .map(([, link]) => link),
)

const hasDownloads = computed(() => pdfExportEnabled || summaryLinks.value.length > 0)

// Without anything to put in it, the "more actions" button is not shown at all
const hasMenuItems = computed(() => hasDownloads.value || isAuthorOrAdmin.value)
</script>

<style scoped>
.negotiation-actions-menu li {
  white-space: nowrap;
}
</style>
