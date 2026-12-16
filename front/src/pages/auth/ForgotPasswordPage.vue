<template>
  <DemandeParEmail
    titre="Mot de passe oublié"
    sous-titre="Entrez votre adresse email pour recevoir un lien de réinitialisation."
    libelle-bouton="Envoyer le lien"
    message-succes="Si cette adresse correspond à un compte, un email vous a été envoyé."
    url="/api/auth/forgot-password"
  />
</template>

<script setup>
import DemandeParEmail from "../../components/auth/DemandeParEmail.vue";
defineOptions({ name: "ForgotPasswordPage" });
</script>
