<script setup>
import {onMounted,onBeforeUnmount,ref,watch} from 'vue'
import * as echarts from 'echarts'
const props=defineProps({option:{type:Object,required:true}, height:{type:String,default:'320px'}})
const node=ref();let chart,observer
onMounted(()=>{chart=echarts.init(node.value);chart.setOption(props.option);observer=new ResizeObserver(()=>chart.resize());observer.observe(node.value)})
watch(()=>props.option,opt=>chart?.setOption(opt,true),{deep:true})
onBeforeUnmount(()=>{observer?.disconnect();chart?.dispose()})
</script>
<template><div ref="node" :style="{height,width:'100%'}" role="img" aria-label="数据可视化图表"></div></template>
