<script setup lang="ts">import {display} from '../api';defineProps<{value:any}>()</script>
<template><span class="status-tag" :class="String(value).toLowerCase()">{{display(value)}}</span></template>
