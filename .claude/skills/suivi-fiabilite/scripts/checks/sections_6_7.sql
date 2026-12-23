-- Sections 6 et 7 du suivi : intégrité et robustesse des données, push, sessions, référentiel.
-- Une ligne par contrôle (controle, valeur) pour que le diff contre le snapshot précédent
-- montre ce qui a bougé. Valeur attendue : 0, sauf indication dans le nom du contrôle.
-- __BORNE__ : heure de Paris du dernier check.
select controle, valeur from (
  select 1 ord, 'concerts_a_venir_incomplets (salle, ville ou url vide)' controle, count(*)::text valeur
    from concerts where date >= current_date and (salle_id is null or ville is null or ville = '' or url is null or url = '')
  union all select 2, 'caps_artistes_au_dela_de_500', count(*)::text
    from (select user_id from user_artistes group by 1 having count(*) > 500) x
  union all select 3, 'caps_salles_au_dela_de_200', count(*)::text
    from (select user_id from user_salles group by 1 having count(*) > 200) x
  union all select 4, 'flyway_en_echec', count(*)::text from flyway_schema_history where success = false
  union all select 5, 'accounts_hash_non_bcrypt', count(*)::text from accounts where password not like '$2%'
  union all select 6, 'accounts_et_users (attendu : egaux)', (select count(*) from accounts) || ' / ' || (select count(*) from users)
  union all select 7, 'nom_norm_salles_majuscules_ou_apostrophe', count(*)::text
    from salles where nom_norm ~ '[A-ZÀ-Ý]' or nom_norm ~ ''''
  union all select 8, 'nom_norm_salles_sans_espace_nom_avec', count(*)::text
    from salles where nom_norm not like '% %' and nom like '% %' and length(nom_norm) > 12
  union all select 9, 'nom_norm_artistes_majuscules_ou_apostrophe', count(*)::text
    from artistes where nom_norm ~ '[A-ZÀ-Ý]' or nom_norm ~ ''''
  union all select 10, 'nom_norm_artistes_sans_espace_nom_avec', count(*)::text
    from artistes where nom_norm not like '% %' and nom like '% %' and length(nom_norm) > 12
  union all select 11, 'wikidata_id_salles_dupliques', count(*)::text
    from (select wikidata_id from salles where wikidata_id is not null group by 1 having count(*) > 1) x
  union all select 12, 'wikidata_id_artistes_dupliques', count(*)::text
    from (select wikidata_id from artistes where wikidata_id is not null group by 1 having count(*) > 1) x
  union all select 13, 'deezer_id_dupliques', count(*)::text
    from (select deezer_id from artistes where deezer_id is not null group by 1 having count(*) > 1) x
  union all select 14, 'artistes_deux_classifications', count(*)::text
    from (select a.id from artistes a join concerts c on c.artiste_id = a.id group by a.id having count(distinct c.classification) > 1) x
  union all select 15, 'artistes_deux_fiches_ticketmaster', count(*)::text
    from (select artiste_id from artiste_sources where source = 'ticketmaster' group by 1 having count(*) > 1) x
  union all select 16, 'hommages_a_venir_avec_artiste_id', count(*)::text
    from evenements e where e.date >= current_date and e.artiste_id is not null
      and exists (select 1 from observations o where o.evenement_id = e.id and o.url ~* '(live-tribute|-tribute-|hommage)')
  union all select 17, 'meme_produit_eventim_sous_plusieurs_fiches', count(*)::text
    from (select o.url from observations o join evenements e on e.id = o.evenement_id
          where o.source = 'eventim' and e.date >= current_date group by 1 having count(distinct o.evenement_id) > 1) x
  union all select 18, 'salles_sans_fiche_ni_suivi (referentiel mort)', count(*)::text
    from salles s where not exists (select 1 from evenements e where e.salle_id = s.id)
      and not exists (select 1 from user_salles us where us.salle_id = s.id)
  union all select 19, 'artistes_sans_fiche_ni_suivi (referentiel mort)', count(*)::text
    from artistes a where not exists (select 1 from evenements e where e.artiste_id = a.id)
      and not exists (select 1 from user_artistes ua where ua.artiste_id = a.id)
  union all select 20, 'artistes_suivis_sans_aucune_source', count(*)::text
    from artistes a where exists (select 1 from user_artistes ua where ua.artiste_id = a.id)
      and not exists (select 1 from artiste_sources s where s.artiste_id = a.id)
  union all select 21, 'fiches_titre_avec_cle_coupee_par_ligature (voir #1667)', count(*)::text
    from evenements where artiste_norm ~ '(^| )(ur|uf)( |$)'
  union all select 22, 'push_abonnements (total / de plus de 90 jours)', count(*) || ' / ' || count(*) filter (where cree_le < now() - interval '90 days')
    from push_abonnements
  union all select 23, 'push_abonnements_avec_echecs_consecutifs', count(*)::text from push_abonnements where echecs_consecutifs > 0
  union all select 24, 'push_coche_sans_appareil', count(*)::text
    from user_config uc where (uc.notif_artistes_push or uc.notif_salles_push)
      and not exists (select 1 from push_abonnements p where p.user_id = uc.user_id)
  union all select 25, 'frequence_jamais_avec_push_coche', count(*)::text
    from user_config where frequence_notifications = 'jamais' and (notif_artistes_push or notif_salles_push)
  union all select 26, 'departements_vides_avec_salles_suivies (à vérifier par compte)', count(*)::text
    from user_config uc where (uc.departements is null or uc.departements = '{}')
      and exists (select 1 from user_salles us where us.user_id = uc.user_id)
  union all select 27, 'logs_admin_auth (nombre / dernier)', count(*) || ' / ' || coalesce(max(ts)::text, '-')
    from logs_admin where source = 'auth'
  union all select 28, 'coherence_salle_dans_la_fenetre', count(*)::text
    from logs_admin where source = 'coherence-salle' and ts > '__BORNE__ Europe/Paris'
  union all select 29, 'app_config_cles', count(*)::text from app_config
  union all select 30, 'sessions (total / expirees)', count(*) || ' / ' || count(*) filter (where expiry_time < extract(epoch from now()) * 1000)
    from spring_session
  union all select 31, 'matches_notifies_dans_la_fenetre', count(*)::text
    from user_matches where notification_envoyee_le > '__BORNE__ Europe/Paris'
  union all select 32, 'fiches_97x_a_venir (dept / nombre)', coalesce(string_agg(dept || ' : ' || n, ', '), 'aucune')
    from (select dept, count(*) n from concerts where date >= current_date and dept like '97%' group by dept) x
) t order by ord;
