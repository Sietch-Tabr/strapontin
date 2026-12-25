<template>
  <section id="preferences" class="parametres-section">
    <h2 class="lecteur-ecran">Préférences</h2>

    <EtatChargement v-if="chargement" />
    <EchecChargement
      v-else-if="echec"
      message="Impossible de charger les préférences."
      @reessayer="charger"
    />
    <template v-else>
      <div class="param-bloc">
        <h3 class="param-libelle">Départements de découverte</h3>
        <form
          class="form-vertical form-compact"
          @submit.prevent="sauvegarderDepartements"
        >
          <div class="form-groupe">
            <label for="departements">Départements</label>
            <input
              id="departements"
              v-model="departements"
              name="departements"
              type="text"
              placeholder="75, 92, 93…"
              autocomplete="off"
              maxlength="1000"
              aria-describedby="aide-departements"
            />
            <p id="aide-departements" class="form-aide">
              Séparés par des virgules (ex. : 75, 92, 93). Utilisés par la page
              Découverte. Pour la Corse, utilisez 2A ou 2B.
            </p>
          </div>
          <button type="submit" class="bouton bouton-primaire">
            Enregistrer
          </button>
        </form>
        <p
          v-for="message in messagesCouverture(departementsSansConcert)"
          :key="message.cle"
          class="alerte alerte-info"
          role="status"
        >
          {{ message.texte }}
        </p>
      </div>

      <div class="param-bloc">
        <h3 id="label-filtre-disponibles" class="param-libelle">
          Concerts disponibles uniquement
        </h3>
        <p class="param-aide">
          Masque les concerts dont la billetterie est fermée (annulés,
          complets…) sur l'accueil et Mes spectacles.
        </p>
        <form class="form-bascule">
          <label class="bascule bascule--succes">
            <input
              v-model="filtreDisponibles"
              type="checkbox"
              aria-labelledby="label-filtre-disponibles"
              @change="sauvegarderFiltres"
            />
            <span class="bascule-curseur"></span>
          </label>
        </form>
      </div>

      <div class="param-bloc">
        <h3 class="param-libelle">Thème de l'interface</h3>
        <div class="theme-choix" role="group" aria-label="Choisir le thème">
          <button
            v-for="opt in optionsTheme"
            :key="opt.valeur"
            type="button"
            class="bouton bouton-bascule"
            :class="{ actif: theme === opt.valeur }"
            :aria-pressed="theme === opt.valeur ? 'true' : 'false'"
            @click="changerTheme(opt.valeur)"
          >
            {{ opt.label }}
          </button>
        </div>
        <p class="param-aide">
          Le mode Automatique suit la préférence de votre appareil.
        </p>
      </div>
    </template>
  </section>
</template>

<script setup>
import EchecChargement from "../EchecChargement.vue";
import { appelApi, lireJson } from "../../utils/api.js";
import { messagesCouverture } from "../../utils/couverture.js";
import { useDepartementsSansConcert } from "../../composables/useDepartementsSansConcert.js";
defineOptions({ name: "ParametresPreferences" });

import { ref, onMounted } from "vue";
import { useToasts } from "../../composables/useToasts.js";
import { useTheme } from "../../composables/useTheme.js";
import EtatChargement from "../EtatChargement.vue";

const { afficherToast } = useToasts();
const { enregistrerTheme, lireThemeCookie } = useTheme();

const chargement = ref(true);
const departements = ref("");
const { departementsSansConcert, chargerDepartementsSansConcert } =
  useDepartementsSansConcert();
const filtreDisponibles = ref(false);
const theme = ref("auto");
const optionsTheme = [
  { valeur: "auto", label: "Automatique" },
  { valeur: "clair", label: "Clair" },
  { valeur: "sombre", label: "Sombre" },
];

const echec = ref(false);

async function charger() {
  chargement.value = true;
  echec.value = false;
  try {
    const rep = await appelApi("/api/user/config");
    if (!rep.ok) throw new Error();
    {
      const config = await lireJson(rep);
      departements.value = config.departements?.join(", ") ?? "";
      chargerDepartementsSansConcert();
      filtreDisponibles.value = config.filtreDisponibles ?? false;
    }
    theme.value = lireThemeCookie() || "auto";
  } catch (_) {
    echec.value = true;
  } finally {
    chargement.value = false;
  }
}

async function sauvegarderDepartements() {
  try {
    const rep = await appelApi("/api/user/config/departements", {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ departements: departements.value }),
    });
    const corps = await lireJson(rep);
    if (rep.ok) {
      if (corps.ignores?.length) {
        afficherToast(
          "Codes ignorés car non reconnus : " + corps.ignores.join(", "),
          "avertissement",
        );
      } else {
        afficherToast("Départements enregistrés.", "succes");
      }
      chargerDepartementsSansConcert();
    } else {
      afficherToast(
        corps.erreur || "Impossible d'enregistrer vos départements.",
        "erreur",
      );
    }
  } catch {
    afficherToast(
      "Impossible d'enregistrer vos départements. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  }
}

async function sauvegarderFiltres() {
  try {
    const rep = await appelApi("/api/user/config/filtres", {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ filtreDisponibles: filtreDisponibles.value }),
    });
    if (!rep.ok) afficherToast("Impossible d'enregistrer le filtre.", "erreur");
  } catch {
    afficherToast(
      "Impossible d'enregistrer vos filtres. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  }
}

async function changerTheme(valeur) {
  theme.value = valeur;
  enregistrerTheme(valeur);
  try {
    const rep = await appelApi("/api/user/config/theme", {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ valeur }),
    });
    if (!rep.ok) afficherToast("Impossible d'enregistrer le thème.", "erreur");
  } catch {
    afficherToast(
      "Impossible d'enregistrer le thème. Vérifiez votre connexion et réessayez.",
      "erreur",
    );
  }
}

onMounted(charger);
</script>

<style scoped>
.theme-choix {
  display: flex;
  gap: var(--espace-4);
  flex-wrap: wrap;
}

.form-bascule {
  display: flex;
  align-items: center;
  gap: var(--espace-6);
}

.bascule {
  display: inline-block;
  position: relative;
  width: 2.5rem;
  height: 1.5rem;
}

.bascule input {
  opacity: 0;
  width: 0;
  height: 0;
  position: absolute;
}

.bascule-curseur {
  position: absolute;
  inset: 0;
  background: var(--border);
  border-radius: var(--radius-pill);
  transition: background 0.2s;
  cursor: pointer;
}

.bascule-curseur::before {
  content: "";
  position: absolute;
  left: 0.1875rem;
  top: 0.1875rem;
  width: 1.125rem;
  height: 1.125rem;
  background: var(--curseur-bascule);
  border-radius: 50%;
  transition: transform 0.2s;
}

.bascule input:focus-visible + .bascule-curseur {
  outline: 2px solid var(--primary);
  outline-offset: 2px;
}

.bascule input:checked + .bascule-curseur {
  background: var(--primary);
}

.bascule input:checked + .bascule-curseur::before {
  transform: translateX(1rem);
}

.bascule--succes input:checked + .bascule-curseur {
  background: var(--succes);
}
</style>
