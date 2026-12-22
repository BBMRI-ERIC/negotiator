<template>
  <!-- Wrapping line under the title: author, ID, submitted, collaborators and (admins) UUID.
       Each item is a soft chip and its icon says what its value is -->
  <div
    class="d-flex flex-wrap align-items-center gap-2"
    :style="{ color: uiConfiguration.secondaryTextColor }"
  >
    <a
      v-if="author.email"
      :href="`mailto:${author.email}`"
      class="meta-link meta-chip"
      :title="`Email ${author.email}`"
      data-test="negotiation-author"
    >
      <i class="bi bi-person" aria-hidden="true" />{{ author.name }}
    </a>
    <span v-else class="meta-chip" data-test="negotiation-author">
      <i class="bi bi-person" aria-hidden="true" />{{ author.name }}
    </span>

    <span
      class="meta-chip"
      :title="$t('negotiationPage.displayId')"
      data-test="negotiation-display-id"
    >
      <i class="bi bi-hash" aria-hidden="true" />
      <template v-if="!isEditingDisplayId">
        <span class="visually-hidden">{{ $t('negotiationPage.displayId') }}</span>
        {{ negotiation.displayId }}
        <button
          v-if="isAdmin"
          type="button"
          class="btn btn-link btn-sm p-0 lh-1"
          :style="{ color: uiConfiguration.primaryTextColor }"
          title="Edit display ID"
          aria-label="Edit display ID"
          @click="startEditDisplayId"
        >
          <i class="bi bi-pencil" />
        </button>
      </template>
      <template v-else>
        <input
          v-model="editedDisplayId"
          type="text"
          class="form-control form-control-sm display-id-input"
          maxlength="20"
          :aria-label="$t('negotiationPage.displayId')"
          :style="{ color: uiConfiguration.secondaryTextColor }"
          @keyup.enter="saveDisplayId"
          @keyup.esc="cancelEditDisplayId"
        />
        <button
          type="button"
          class="btn btn-sm btn-success p-0 px-1"
          title="Save"
          aria-label="Save"
          @click="saveDisplayId"
        >
          <i class="bi bi-check-lg" />
        </button>
        <button
          type="button"
          class="btn btn-sm btn-secondary p-0 px-1"
          title="Cancel"
          aria-label="Cancel"
          @click="cancelEditDisplayId"
        >
          <i class="bi bi-x-lg" />
        </button>
      </template>
    </span>

    <span class="meta-chip" data-test="negotiation-submitted-at">
      <i class="bi bi-calendar3" aria-hidden="true" />Submitted
      <TimeStamp :value="negotiation.creationDate" :muted="true" />
    </span>

    <template v-if="collaboratorsEnabled">
      <div class="dropdown">
        <button
          type="button"
          class="btn btn-link meta-link meta-chip dropdown-toggle"
          data-bs-toggle="dropdown"
          aria-expanded="false"
          data-test="negotiation-collaborators-button"
        >
          <i class="bi bi-people" aria-hidden="true" />{{ collaborators.length }}
          {{ collaborators.length === 1 ? 'collaborator' : 'collaborators' }}
        </button>
        <ul class="dropdown-menu collaborators-menu" data-test="negotiation-collaborators-menu">
          <li v-if="collaborators.length === 0" class="dropdown-item-text text-muted small">
            No collaborators yet.
          </li>
          <li
            v-for="collaborator in collaborators"
            :key="collaborator.id"
            class="dropdown-item-text d-flex align-items-center justify-content-between gap-3"
          >
            <span class="text-truncate">{{ collaborator.name }}</span>
            <button
              v-if="canRemoveCollaborator(collaborator)"
              type="button"
              class="btn btn-sm btn-link text-danger p-0 flex-shrink-0"
              :title="isSelf(collaborator) ? 'Leave negotiation' : 'Remove collaborator'"
              :aria-label="isSelf(collaborator) ? 'Leave negotiation' : 'Remove collaborator'"
              @click="promptRemoveCollaborator(collaborator)"
            >
              <i class="bi bi-person-x-fill" />
            </button>
          </li>
        </ul>
      </div>
    </template>

    <template v-if="isAdmin">
      <button
        type="button"
        class="btn btn-link meta-link meta-chip"
        :title="`Copy UUID ${negotiation.id}`"
        data-test="negotiation-uuid"
        @click="copyUuid"
      >
        <i class="bi bi-copy" aria-hidden="true" />UUID
      </button>
    </template>

    <!-- Fixed-position, so it doesn't take a place in the row -->
    <RemoveCollaboratorModal
      v-model:is-open="isRemoveCollaboratorModalOpen"
      :collaborator="collaboratorToRemove"
      :negotiation-id="negotiation.id"
      :is-self="isRemovingSelf"
      @collaborator-removed="handleCollaboratorRemoved"
    />
  </div>
</template>

<script setup>
import { ref, computed } from 'vue'
import axios from 'axios'
import { useRouter } from 'vue-router'
import TimeStamp from '@/components/ui/TimeStamp.vue'
import RemoveCollaboratorModal from '@/components/modals/RemoveCollaboratorModal.vue'
import { apiPaths, getBearerHeaders } from '../config/apiPaths'
import { useNotificationsStore } from '../store/notifications'
import { useUserStore } from '../store/user.js'
import { useFeatureFlags } from '@/composables/useFeatureFlags.js'

const { collaborators: collaboratorsEnabled } = useFeatureFlags()

const props = defineProps({
  negotiation: { type: Object, required: true },
  author: { type: Object, required: true },
  // Owned by the page, because collaborators can also be added from outside this component
  collaborators: { type: Array, default: () => [] },
  uiConfiguration: { type: Object, required: true },
  isAdmin: { type: Boolean, default: false },
})

const emit = defineEmits(['collaborator-removed', 'update-display-id'])

const notifications = useNotificationsStore()
const userStore = useUserStore()
const router = useRouter()

const isEditingDisplayId = ref(false)
const editedDisplayId = ref('')
const collaboratorToRemove = ref(null)
const isRemoveCollaboratorModalOpen = ref(false)

const isAuthor = computed(
  () => userStore.userInfo?.subjectId && userStore.userInfo.subjectId === props.author?.subjectId,
)

const isAuthorOrAdmin = computed(() => Boolean(isAuthor.value) || props.isAdmin)

const isRemovingSelf = computed(
  () => Boolean(collaboratorToRemove.value) && isSelf(collaboratorToRemove.value),
)

function isSelf(collaborator) {
  return Boolean(userStore.userInfo?.id) && userStore.userInfo.id === collaborator?.id
}

function canRemoveCollaborator(collaborator) {
  return isAuthorOrAdmin.value || isSelf(collaborator)
}

function promptRemoveCollaborator(collaborator) {
  collaboratorToRemove.value = collaborator
  isRemoveCollaboratorModalOpen.value = true
}

function handleCollaboratorRemoved(collaborator) {
  const removedSelf = isSelf(collaborator)
  collaboratorToRemove.value = null

  // A collaborator who left has lost access, so leave the page instead of asking the parent
  // to refetch a list it can no longer read
  if (removedSelf && !isAuthorOrAdmin.value) {
    router.push({ name: 'researcher' })
    return
  }
  emit('collaborator-removed', collaborator)
}

async function copyUuid() {
  try {
    await navigator.clipboard.writeText(props.negotiation.id)
    notifications.setNotification('UUID copied to clipboard')
  } catch {
    notifications.setNotification('Could not copy the UUID: ' + props.negotiation.id)
  }
}

function startEditDisplayId() {
  editedDisplayId.value = props.negotiation.displayId
  isEditingDisplayId.value = true
}

function cancelEditDisplayId() {
  isEditingDisplayId.value = false
  editedDisplayId.value = ''
}

async function saveDisplayId() {
  if (!editedDisplayId.value || editedDisplayId.value === props.negotiation.displayId) {
    cancelEditDisplayId()
    return
  }

  try {
    await axios.patch(
      `${apiPaths.BASE_API_PATH}/negotiations/${props.negotiation.id}`,
      { displayId: editedDisplayId.value },
      { headers: getBearerHeaders() },
    )

    // Emit event to update the negotiation in the parent component
    emit('update-display-id', editedDisplayId.value)

    notifications.setNotification('Display ID updated')
    isEditingDisplayId.value = false
    editedDisplayId.value = ''
  } catch (error) {
    notifications.setNotification(
      'Could not update the display ID: ' + (error.response?.data?.message || error.message),
    )
  }
}
</script>

<style scoped>
/* Each detail is a soft grey chip, so the items read as separate fields at any width; grey keeps
   the filled, coloured status badge the strongest element in the header. Declared after
   Bootstrap's .btn, and scoped, so its padding and border win on the button chips */
.meta-chip {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  padding: 0.125rem 0.625rem;
  border: 0;
  border-radius: var(--bs-border-radius-pill);
  background-color: var(--bs-tertiary-bg);
  line-height: 1.5;
}

/* Links and buttons keep the line's text colour; a darker chip shows they can be clicked */
.meta-link {
  color: inherit;
  text-decoration: none;
}
.meta-link:hover,
.meta-link:focus-visible,
.meta-link[aria-expanded='true'] {
  color: inherit;
  background-color: var(--bs-secondary-bg);
}

/* The same visible focus ring for the author link and the buttons, in place of Bootstrap's
   faint button shadow; it follows the chip's rounded shape */
.meta-link:focus-visible {
  outline: 2px solid currentColor;
  outline-offset: 2px;
  box-shadow: none;
}

.display-id-input {
  width: 12rem;
}

.collaborators-menu {
  min-width: 14rem;
  max-width: 20rem;
}
</style>
