<template>
  <section id="logs" class="admin-section">
    <div class="param-bloc">
      <h3 class="param-libelle">Journaux applicatifs</h3>
      <div class="logs-filtres">
        <div class="logs-filtres-source">
          <label for="filtre-source" class="logs-filtre-libelle texte-note"
            >Source :</label
          >
          <select
            id="filtre-source"
            v-model="filtreSource"
            class="logs-filtre-select champ-compact"
          >
            <option value="">Toutes</option>
            <option value="auth">auth</option>
            <option value="admin">admin</option>
            <option value="push">push</option>
            <option value="web">web</option>
            <option value="worker">worker</option>
          </select>
        </div>
        <div
          class="logs-filtres-niveaux"
          role="group"
          aria-label="Filtrer par niveau de log"
        >
          <span class="logs-filtre-libelle texte-note">Niveau :</span>
          <button
            v-for="niv in ['info', 'warn', 'error']"
            :key="niv"
            type="button"
            class="bouton bouton-bascule bouton-petit"
            :data-niveau="niv"
            :class="{ actif: filtresNiveaux.has(niv) }"
            :aria-pressed="filtresNiveaux.has(niv) ? 'true' : 'false'"
            @click="toggleNiveau(niv)"
          >
            {{ niv }}
          </button>
        </div>
        <span class="log-compte texte-discret" aria-live="polite"
          >{{ logsVisibles }} / {{ logs.length }}</span
        >
        <button
          type="button"
          class="bouton bouton-secondaire bouton-petit"
          @click="reinitialiserFiltres"
        >
          Réinitialiser
        </button>
        <button
          type="button"
          class="bouton bouton-secondaire bouton-petit"
          @click="charger"
        >
          Rafraîchir
        </button>
      </div>
      <p
        v-if="filtresNiveaux.size > 0 && !filtresNiveaux.has('info')"
        class="logs-note-info texte-note"
      >
        Les logs de niveau info sont masqués par défaut. Activez-les via le
        filtre ci-dessus.
      </p>
      <EtatChargement v-if="chargement" />
      <EchecChargement
        v-else-if="echec"
        message="Impossible de charger les journaux."
        @reessayer="charger"
      />
      <div v-else-if="logs.length" class="logs-conteneur">
        <div class="table-conteneur table-cartes">
          <table id="table-logs">
            <thead>
              <tr>
                <th scope="col">Horodatage</th>
                <th scope="col">Niveau</th>
                <th scope="col">Source</th>
                <th scope="col">Message</th>
              </tr>
            </thead>
            <tbody>
              <template
                v-for="entree in logsAffiches"
                :key="entree.ts + entree.source + entree.message"
              >
                <tr
                  v-show="logVisible(entree)"
                  :class="
                    entree.niveau === 'error'
                      ? 'log-erreur'
                      : entree.niveau === 'warn'
                        ? 'log-avertissement'
                        : ''
                  "
                >
                  <td class="log-ts" data-label="Horodatage">
                    {{ formaterTs(entree.ts) }}
                  </td>
                  <td data-label="Niveau">{{ entree.niveau }}</td>
                  <td data-label="Source">{{ entree.source }}</td>
                  <td class="log-message" data-label="Message">
                    {{ entree.message }}
                    <div v-if="entree.metaParsee" class="log-meta">
                      <span
                        v-for="(val, cle) in entree.metaParsee"
                        :key="cle"
                        class="log-meta-item"
                        >{{ cle }}: {{ val }}</span
                      >
                    </div>
                  </td>
                </tr>
              </template>
            </tbody>
          </table>
        </div>
      </div>
      <p v-else class="etat-vide-texte">Aucun log pour l'instant.</p>
      <p v-if="logs.length && !logsVisibles" class="etat-vide-texte">
        Aucun log ne correspond à ces filtres.
      </p>
    </div>
  </section>
</template>

<script setup>
import EchecChargement from "../EchecChargement.vue";
import { useRafraichirAuRetour } from "../../composables/useRafraichirAuRetour.js";
import { appelApi, lireJson } from "../../utils/api.js";
defineOptions({ name: "AdminLogs" });

import { ref, shallowRef, computed, onMounted } from "vue";
import { formaterTs } from "../../composables/useDates.js";
import EtatChargement from "../EtatChargement.vue";

const chargement = ref(true);
const echec = ref(false);
const logs = shallowRef([]);
const filtreSource = ref("");
const filtresNiveaux = ref(new Set(["warn", "error"]));

// Pré-calcule metaParsee une seule fois par entrée (au lieu de deux parseMeta par rendu).
const logsAffiches = computed(() =>
  logs.value.map((entree) => ({
    ...entree,
    metaParsee: parseMeta(entree.meta),
  })),
);

const logsVisibles = computed(() => logs.value.filter(logVisible).length);

function logVisible(entree) {
  const okSource = !filtreSource.value || entree.source === filtreSource.value;
  const okNiveau =
    filtresNiveaux.value.size === 0 || filtresNiveaux.value.has(entree.niveau);
  return okSource && okNiveau;
}

function toggleNiveau(niv) {
  const s = new Set(filtresNiveaux.value);
  if (s.has(niv)) s.delete(niv);
  else s.add(niv);
  filtresNiveaux.value = s;
}

function reinitialiserFiltres() {
  filtreSource.value = "";
  filtresNiveaux.value = new Set(["warn", "error"]);
}

function parseMeta(meta) {
  if (!meta) return null;
  try {
    const obj = JSON.parse(meta);
    if (
      typeof obj !== "object" ||
      Array.isArray(obj) ||
      !Object.keys(obj).length
    )
      return null;
    return obj;
  } catch {
    return null;
  }
}

async function charger() {
  try {
    const rep = await appelApi("/api/admin/logs");
    if (!rep.ok) throw new Error();
    logs.value = await lireJson(rep);
    echec.value = false;
  } catch (_) {
    echec.value = true;
  } finally {
    chargement.value = false;
  }
}

onMounted(charger);
useRafraichirAuRetour(charger);
</script>

<style scoped>
/* Variante compacte des cartes partagées : une ligne de journal par carte, sans libellés. */
@container table-cartes (max-width: 700px) {
  .logs-conteneur tr {
    margin-bottom: var(--espace-3);
  }

  .logs-conteneur tr.log-erreur {
    border-left: 3px solid var(--danger);
  }

  .logs-conteneur tr.log-avertissement {
    border-left: 3px solid var(--warning);
  }

  .logs-conteneur td {
    display: block;
    padding: var(--espace-3) var(--espace-6);
    font-size: var(--texte-s);
  }

  .logs-conteneur td::before {
    display: none;
  }

  .logs-conteneur td[data-label="Niveau"] {
    font-size: var(--texte-xs);
    padding-bottom: 0;
  }

  .logs-conteneur td[data-label="Source"] {
    font-size: var(--texte-xs);
    color: var(--fg-muted);
    padding-top: 0;
  }

  .logs-conteneur td.log-ts {
    font-size: var(--texte-xs);
    color: var(--fg-muted);
    padding-bottom: 0;
  }

  .logs-conteneur td.log-message {
    padding-top: var(--espace-2);
    padding-bottom: var(--espace-4);
    overflow-wrap: anywhere;
  }
}

.log-erreur td {
  background: var(--danger-bg);
}

.log-avertissement td {
  background: var(--avertissement-bg);
}

.logs-filtres {
  display: flex;
  gap: var(--espace-6);
  align-items: center;
  margin-bottom: var(--espace-6);
  flex-wrap: wrap;
}

.logs-filtres-source {
  display: flex;
  align-items: center;
  gap: var(--espace-3);
}

.logs-filtres-niveaux {
  display: flex;
  align-items: center;
  gap: var(--espace-2);
}

.logs-note-info {
  margin-bottom: var(--espace-4);
  font-style: italic;
}

.logs-filtre-select {
  width: auto;
}

.log-compte {
  margin-left: auto;
  font-variant-numeric: tabular-nums;
}

.log-meta {
  display: flex;
  flex-wrap: wrap;
  gap: var(--espace-3);
  margin-top: var(--espace-2);
}

.log-meta-item {
  font-size: var(--texte-2xs);
  color: var(--fg-muted);
  background: var(--bg-muted);
  padding: var(--espace-1) var(--espace-3);
  border-radius: var(--radius-s);
  font-family: monospace;
}
</style>
