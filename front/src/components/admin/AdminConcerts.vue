<template>
  <section id="concerts" class="admin-section">
    <div class="param-bloc">
      <h3 class="param-libelle">Concerts à confirmer</h3>
      <p class="param-aide">
        Concerts absents des billetteries depuis plusieurs passages : annulés ou
        simplement retirés de la vente. Gardez-les ou supprimez-les.
      </p>
      <p
        v-if="!chargement && !echec && !concerts.length"
        class="etat-vide-texte"
      >
        Aucun concert flagué pour suppression pour l'instant.
      </p>
      <EtatChargement v-if="chargement" />
      <EchecChargement
        v-else-if="echec"
        message="Impossible de charger les concerts à confirmer."
        @reessayer="charger"
      />
      <div v-else-if="concerts.length" class="table-conteneur table-cartes">
        <table id="table-concerts-a-confirmer">
          <thead>
            <tr>
              <th scope="col">Artiste</th>
              <th scope="col">Salle</th>
              <th scope="col">Ville</th>
              <th scope="col">Date</th>
              <th scope="col">Absences</th>
              <th scope="col">Situation</th>
              <th scope="col">Flagué le</th>
              <th scope="col">Actions</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="concert in concerts" :key="concert.id">
              <td data-label="Artiste">{{ concert.artiste }}</td>
              <td data-label="Salle">{{ concert.salle }}</td>
              <td data-label="Ville">{{ concert.ville }}</td>
              <td data-label="Date">
                {{ formaterAvecHeure(concert.date, concert.heure) }}
              </td>
              <td data-label="Absences">{{ concert.absencesConsecutives }}</td>
              <td data-label="Situation">
                <span :class="classeSituation(concert.situation)">{{
                  libelleSituation(concert.situation)
                }}</span>
              </td>
              <td data-label="Flagué le">
                {{ formaterInstant(concert.suppressionSuggereeLe) }}
              </td>
              <td data-label="" class="source-actions">
                <button
                  type="button"
                  class="bouton bouton-secondaire bouton-petit"
                  @click="annuler(concert)"
                >
                  Annuler (garder)
                </button>
                <button
                  type="button"
                  class="bouton bouton-danger bouton-petit"
                  @click="ouvrirConfirmation(concert)"
                >
                  Supprimer
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <PaginationListe
        admin
        :page="page"
        :total-pages="totalPages"
        :total="total"
        libelle-total="concerts"
        @changer="allerPage"
      />
    </div>
  </section>

  <dialog
    ref="dialogSuppressionRef"
    aria-labelledby="titre-suppression-concert"
    aria-modal="true"
  >
    <div class="dialog-entete">
      <h2 id="titre-suppression-concert" class="dialog-titre">
        Supprimer définitivement
      </h2>
    </div>
    <p v-if="concertASupprimer">
      Supprimer « {{ concertASupprimer.artiste }} » à «
      {{ concertASupprimer.salle }} » du
      {{ formaterAvecHeure(concertASupprimer.date, concertASupprimer.heure) }} ?
      Action irréversible.
    </p>
    <div class="dialog-pied">
      <button
        type="button"
        class="bouton bouton-danger"
        :disabled="enCoursSuppression"
        @click="confirmerSuppression"
      >
        Supprimer
      </button>
      <button
        type="button"
        class="bouton bouton-texte"
        @click="fermerConfirmation"
      >
        Annuler
      </button>
    </div>
  </dialog>
</template>

<script setup>
import EchecChargement from "../EchecChargement.vue";
import { pageVidee } from "../../utils/pageVidee.js";
import PaginationListe from "../PaginationListe.vue";
import { appelApi, lireJson } from "../../utils/api.js";
defineOptions({ name: "AdminConcerts" });

import { ref, shallowRef, onMounted, onUnmounted } from "vue";
import { useToasts } from "../../composables/useToasts.js";
import { useDialog } from "../../composables/useDialog.js";
import {
  formaterAvecHeure,
  formaterInstant,
} from "../../composables/useDates.js";
import {
  classeSituation,
  libelleSituation,
} from "../../utils/situationConcert.js";
import EtatChargement from "../EtatChargement.vue";

const { afficherToast } = useToasts();

const chargement = ref(true);
const concerts = shallowRef([]);
const page = ref(0);
const totalPages = ref(1);
const total = ref(0);
const controleur = new AbortController();

const {
  dialogRef: dialogSuppressionRef,
  ouvrir: ouvrirDialogSuppression,
  fermer: fermerConfirmation,
} = useDialog();
const concertASupprimer = ref(null);
const enCoursSuppression = ref(false);

const echec = ref(false);

async function charger() {
  chargement.value = true;
  echec.value = false;
  let relire = false;
  try {
    const rep = await appelApi(
      `/api/admin/concerts-a-confirmer?page=${page.value}`,
      { signal: controleur.signal },
    );
    if (rep.ok) {
      const data = await lireJson(rep);
      concerts.value = data.concerts ?? [];
      page.value = data.page ?? 0;
      totalPages.value = data.totalPages ?? 1;
      total.value = data.total ?? 0;
      const precedente = pageVidee(
        concerts.value.length,
        page.value,
        totalPages.value,
      );
      if (precedente !== null) {
        page.value = precedente;
        relire = true;
        return;
      }
    } else {
      echec.value = true;
    }
  } catch (e) {
    if (e.name !== "AbortError") echec.value = true;
  } finally {
    chargement.value = false;
    // Après le « finally », qui effacerait sinon l'attente de la relecture.
    if (relire) charger();
  }
}

function allerPage(n) {
  page.value = Math.max(0, Math.min(n, totalPages.value - 1));
  charger();
}

async function annuler(concert) {
  try {
    const rep = await appelApi(
      `/api/admin/concerts-a-confirmer/${concert.id}/annuler`,
      {
        method: "POST",
        signal: controleur.signal,
      },
    );
    if (rep.ok) {
      afficherToast(
        "Concert conservé, il ne sera plus signalé à supprimer.",
        "succes",
      );
      await charger();
    } else {
      afficherToast("Impossible de conserver ce concert.", "erreur");
    }
  } catch (e) {
    if (e.name !== "AbortError")
      afficherToast(
        "Impossible de conserver ce concert. Vérifiez votre connexion et réessayez.",
        "erreur",
      );
  }
}

function ouvrirConfirmation(concert) {
  concertASupprimer.value = concert;
  ouvrirDialogSuppression();
}

async function confirmerSuppression() {
  if (!concertASupprimer.value || enCoursSuppression.value) return;
  enCoursSuppression.value = true;
  try {
    const rep = await appelApi(
      `/api/admin/concerts-a-confirmer/${concertASupprimer.value.id}/confirmer`,
      { method: "POST", signal: controleur.signal },
    );
    if (rep.ok) {
      fermerConfirmation();
      afficherToast("Concert supprimé.", "succes");
      await charger();
    } else {
      afficherToast("Impossible de supprimer ce concert.", "erreur");
    }
  } catch (e) {
    if (e.name !== "AbortError")
      afficherToast(
        "Impossible de supprimer ce concert. Vérifiez votre connexion et réessayez.",
        "erreur",
      );
  } finally {
    enCoursSuppression.value = false;
  }
}

onMounted(charger);
onUnmounted(() => controleur.abort());
</script>
