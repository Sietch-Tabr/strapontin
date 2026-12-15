<template>
  <DemandeParEmail
    titre="Identifiant oublié"
    sous-titre="Entrez l'adresse email de votre compte pour recevoir votre identifiant."
    libelle-bouton="Recevoir mon identifiant"
    message-succes="Si cette adresse correspond à un compte, un email contenant son identifiant vous a été envoyé."
    url="/api/auth/forgot-username"
  />
</template>

<script setup>
import DemandeParEmail from "../../components/auth/DemandeParEmail.vue";
defineOptions({ name: "ForgotUsernamePage" });
</script>
